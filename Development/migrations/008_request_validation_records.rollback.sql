/*
  UniCal migration 008 rollback — Request validation history
  REVIEW ONLY — DO NOT EXECUTE OR DEPLOY.
  Target for static catalog review: Microsoft SQL Server 2022 (16.x).
  Catalog references are checked against the SQL Server 2022 documentation.
  This statement is not live-server compatibility verification.

  This rollback intentionally refuses to remove any validation records. It also
  requires explicit review of the live object before dropping an empty table.
*/
SET XACT_ABORT ON;
GO

DECLARE @rollbackExecutionApproved bit = 0;
DECLARE @reviewedCompatibleStructure bit = 0;
IF @rollbackExecutionApproved <> 1
    THROW 58010, 'REVIEW ONLY: migration 008 rollback is not authorized for execution or deployment.', 1;
IF @reviewedCompatibleStructure <> 1
    THROW 58011, 'FAIL-CLOSED: inspect and approve the exact live table, keys, constraints, foreign keys, and index before rollback.', 1;
IF ISNULL(HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'VIEW DEFINITION'), 0) <> 1
    THROW 58011, 'FAIL-CLOSED: database VIEW DEFINITION is required to inspect all table features and dependencies safely.', 1;

BEGIN TRY
    BEGIN TRANSACTION;

    IF OBJECT_ID(N'dbo.RequestValidationRecords', N'U') IS NULL
        THROW 58012, 'FAIL-CLOSED: dbo.RequestValidationRecords is absent or not a table.', 1;

    DECLARE @tableId int = OBJECT_ID(N'dbo.RequestValidationRecords', N'U');
    DECLARE @stageCheck nvarchar(max), @resultCheck nvarchar(max);
    DECLARE @ledgerType int = NULL;
    DECLARE @databaseCollation sysname = CONVERT(sysname, DATABASEPROPERTYEX(DB_NAME(), N'Collation'));
    DECLARE @defaultFilegroupId int;
    SELECT @defaultFilegroupId = data_space_id FROM sys.filegroups WHERE is_default = 1;
    IF @databaseCollation IS NULL OR @defaultFilegroupId IS NULL
        THROW 58013, 'FAIL-CLOSED: database collation or default filegroup could not be determined.', 1;
    IF NOT EXISTS (SELECT 1 FROM sys.columns c JOIN sys.identity_columns ic
                    ON ic.object_id=c.object_id AND ic.column_id=c.column_id
                    WHERE c.object_id=@tableId AND c.name=N'validationId'
                      AND c.system_type_id=TYPE_ID(N'int') AND c.user_type_id=TYPE_ID(N'int')
                      AND c.is_nullable=0 AND c.is_identity=1
                      AND ic.is_not_for_replication=0
                      AND CONVERT(bigint,ic.seed_value)=1 AND CONVERT(bigint,ic.increment_value)=1)
       OR (SELECT COUNT(*) FROM sys.identity_columns WHERE object_id=@tableId) <> 1
       OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=@tableId AND name=N'requestId'
                       AND system_type_id=TYPE_ID(N'int') AND user_type_id=TYPE_ID(N'int') AND is_nullable=0)
       OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=@tableId AND name=N'validationStage'
                       AND system_type_id=TYPE_ID(N'varchar') AND user_type_id=TYPE_ID(N'varchar')
                       AND max_length=20 AND is_nullable=0 AND collation_name=@databaseCollation)
       OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=@tableId AND name=N'validationResult'
                       AND system_type_id=TYPE_ID(N'varchar') AND user_type_id=TYPE_ID(N'varchar')
                       AND max_length=20 AND is_nullable=0 AND collation_name=@databaseCollation)
       OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=@tableId AND name=N'details'
                       AND system_type_id=TYPE_ID(N'nvarchar') AND user_type_id=TYPE_ID(N'nvarchar')
                       AND max_length=-1 AND is_nullable=1)
       OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=@tableId AND name=N'checkedAt'
                       AND system_type_id=TYPE_ID(N'datetime2') AND user_type_id=TYPE_ID(N'datetime2')
                       AND scale=7 AND is_nullable=0)
       OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=@tableId AND name=N'validatedByUserId'
                       AND system_type_id=TYPE_ID(N'int') AND user_type_id=TYPE_ID(N'int') AND is_nullable=1)
       OR (SELECT COUNT(*) FROM sys.columns WHERE object_id=@tableId) <> 7
        THROW 58013, 'FAIL-CLOSED: table columns do not exactly match the proposed migration structure.', 1;

    /* Refuse column-level features that an ordinary CREATE TABLE draft does not create. */
    IF EXISTS (SELECT 1 FROM sys.columns
                WHERE object_id=@tableId
                  AND (is_computed=1 OR is_rowguidcol=1 OR is_sparse=1 OR is_column_set=1
                       OR is_filestream=1 OR is_masked=1 OR is_hidden=1
                       OR generated_always_type<>0 OR encryption_type IS NOT NULL
                       OR (name<>N'validationId' AND is_identity=1)))
        THROW 58013, 'FAIL-CLOSED: an encrypted, masked, sparse, hidden, generated, computed, FILESTREAM, column-set, or unexpected identity column exists.', 1;

    /* Temporal metadata exists on supported SQL Server versions. Ledger metadata
       is queried dynamically so this draft also parses on versions predating ledger. */
    IF EXISTS (SELECT 1 FROM sys.tables
                WHERE object_id=@tableId
                  AND (temporal_type<>0 OR history_table_id<>0
                       OR is_memory_optimized=1 OR is_filetable=1
                       OR is_tracked_by_cdc=1 OR is_replicated=1
                       OR is_merge_published=1 OR is_sync_tran_subscribed=1))
        THROW 58013, 'FAIL-CLOSED: temporal, memory-optimized, FileTable, CDC, or replication features are present.', 1;

    IF EXISTS (SELECT 1 FROM sys.external_tables WHERE object_id=@tableId)
       OR EXISTS (SELECT 1 FROM sys.security_predicates WHERE target_object_id=@tableId)
       OR EXISTS (SELECT 1 FROM sys.fulltext_indexes WHERE object_id=@tableId)
        THROW 58013, 'FAIL-CLOSED: external-table, security-policy, or full-text features are present.', 1;

    IF ISNULL(TRY_CONVERT(int, PARSENAME(CONVERT(varchar(32), SERVERPROPERTY('ProductVersion')), 4)), 0) <> 16
        THROW 58013, 'FAIL-CLOSED: this static draft requires SQL Server 2022 (16.x) catalog metadata.', 1;

    BEGIN
        EXEC sys.sp_executesql
            N'SELECT @typeOut=ledger_type FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @typeOut int OUTPUT',
            @objectId=@tableId, @typeOut=@ledgerType OUTPUT;
        IF @ledgerType IS NULL OR @ledgerType<>0
            THROW 58013, 'FAIL-CLOSED: ledger metadata is nonzero or could not be classified.', 1;
    END;
    BEGIN
        DECLARE @ledgerViewId int = NULL;
        EXEC sys.sp_executesql
            N'SELECT @viewOut=ledger_view_id FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @viewOut int OUTPUT',
            @objectId=@tableId, @viewOut=@ledgerViewId OUTPUT;
        IF @ledgerViewId IS NOT NULL
            THROW 58013, 'FAIL-CLOSED: table is associated with a ledger view.', 1;
    END;
    BEGIN
        DECLARE @isDroppedLedgerTable bit = NULL;
        EXEC sys.sp_executesql
            N'SELECT @droppedOut=is_dropped_ledger_table FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @droppedOut bit OUTPUT',
            @objectId=@tableId, @droppedOut=@isDroppedLedgerTable OUTPUT;
        IF @isDroppedLedgerTable IS NULL OR @isDroppedLedgerTable<>0
            THROW 58013, 'FAIL-CLOSED: dropped-ledger metadata is nonzero or could not be classified.', 1;
    END;

    BEGIN
        DECLARE @isNode bit = NULL, @isEdge bit = NULL;
        EXEC sys.sp_executesql
            N'SELECT @nodeOut=is_node, @edgeOut=is_edge FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @nodeOut bit OUTPUT, @edgeOut bit OUTPUT',
            @objectId=@tableId, @nodeOut=@isNode OUTPUT, @edgeOut=@isEdge OUTPUT;
        IF @isNode IS NULL OR @isEdge IS NULL OR @isNode<>0 OR @isEdge<>0
            THROW 58013, 'FAIL-CLOSED: graph-table metadata is nonzero or could not be classified.', 1;
    END;
    BEGIN
        DECLARE @remoteArchiveEnabled bit = NULL;
        EXEC sys.sp_executesql
            N'SELECT @archiveOut=is_remote_data_archive_enabled FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @archiveOut bit OUTPUT',
            @objectId=@tableId, @archiveOut=@remoteArchiveEnabled OUTPUT;
        IF @remoteArchiveEnabled IS NULL OR @remoteArchiveEnabled<>0
            THROW 58013, 'FAIL-CLOSED: remote-archive metadata is enabled or could not be classified.', 1;
    END;

    SELECT @stageCheck = UPPER(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(cc.definition,
                            N'[',N''),N']',N''),N'(',N''),N')',N''),N' ',N''),NCHAR(9),N''),NCHAR(10),N''),NCHAR(13),N''))
      FROM sys.check_constraints cc
     WHERE cc.parent_object_id=@tableId AND cc.name=N'CK_RequestValidationRecords_Stage'
       AND cc.parent_column_id=0
       AND cc.is_disabled=0 AND cc.is_not_trusted=0
       AND cc.is_not_for_replication=0 AND cc.is_system_named=0
       AND cc.uses_database_collation=0;
    SELECT @resultCheck = UPPER(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(cc.definition,
                            N'[',N''),N']',N''),N'(',N''),N')',N''),N' ',N''),NCHAR(9),N''),NCHAR(10),N''),NCHAR(13),N''))
      FROM sys.check_constraints cc
     WHERE cc.parent_object_id=@tableId AND cc.name=N'CK_RequestValidationRecords_Result'
       AND cc.parent_column_id=0
       AND cc.is_disabled=0 AND cc.is_not_trusted=0
       AND cc.is_not_for_replication=0 AND cc.is_system_named=0
       AND cc.uses_database_collation=0;

    IF (SELECT COUNT(*) FROM sys.key_constraints WHERE parent_object_id=@tableId) <> 1
       OR NOT EXISTS (SELECT 1 FROM sys.key_constraints kc JOIN sys.index_columns ic
                    ON ic.object_id=kc.parent_object_id AND ic.index_id=kc.unique_index_id
                    JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
                    WHERE kc.parent_object_id=@tableId AND kc.name=N'PK_RequestValidationRecords'
                      AND kc.type='PK' AND kc.is_system_named=0
                      AND ic.key_ordinal=1 AND c.name=N'validationId'
                      AND EXISTS (SELECT 1 FROM sys.indexes ix WHERE ix.object_id=kc.parent_object_id
                                   AND ix.index_id=kc.unique_index_id AND ix.name=N'PK_RequestValidationRecords'
                                   AND ix.is_primary_key=1 AND ix.is_unique=1 AND ix.type=1
                                   AND ix.is_disabled=0 AND ix.is_hypothetical=0
                                   AND ix.fill_factor=0 AND ix.is_padded=0 AND ix.ignore_dup_key=0
                                   AND ix.allow_row_locks=1 AND ix.allow_page_locks=1
                                   AND ix.optimize_for_sequential_key=0
                                   AND ix.suppress_dup_key_messages=0
                                   AND ix.is_unique_constraint=0 AND ix.has_filter=0
                                   AND ix.filter_definition IS NULL AND ix.compression_delay IS NULL)
                      AND (SELECT COUNT(*) FROM sys.index_columns kic
                            WHERE kic.object_id=kc.parent_object_id AND kic.index_id=kc.unique_index_id
                              AND kic.key_ordinal>0)=1
                      AND (SELECT COUNT(*) FROM sys.index_columns kic
                            WHERE kic.object_id=kc.parent_object_id AND kic.index_id=kc.unique_index_id)=1)
       OR (SELECT COUNT(*) FROM sys.foreign_keys WHERE parent_object_id=@tableId) <> 2
       OR EXISTS (SELECT 1 FROM sys.default_constraints WHERE parent_object_id=@tableId)
       OR NOT EXISTS (SELECT 1 FROM sys.foreign_keys fk
                       WHERE fk.parent_object_id=@tableId AND fk.name=N'FK_RequestValidationRecords_Requests'
                         AND fk.is_system_named=0
                         AND fk.referenced_object_id=OBJECT_ID(N'dbo.Requests',N'U')
                         AND fk.delete_referential_action=0 AND fk.update_referential_action=0
                         AND fk.is_disabled=0 AND fk.is_not_trusted=0 AND fk.is_not_for_replication=0
                         AND (SELECT COUNT(*) FROM sys.foreign_key_columns fkc WHERE fkc.constraint_object_id=fk.object_id)=1
                         AND fk.key_index_id>0
                         AND EXISTS (SELECT 1 FROM sys.foreign_key_columns fkc
                                      JOIN sys.columns pc ON pc.object_id=fkc.parent_object_id AND pc.column_id=fkc.parent_column_id
                                      JOIN sys.columns rc ON rc.object_id=fkc.referenced_object_id AND rc.column_id=fkc.referenced_column_id
                                      JOIN sys.indexes rix ON rix.object_id=fk.referenced_object_id
                                                           AND rix.index_id=fk.key_index_id
                                      JOIN sys.index_columns ric ON ric.object_id=rix.object_id
                                                                AND ric.index_id=rix.index_id
                                                                AND ric.column_id=fkc.referenced_column_id
                                                                AND ric.key_ordinal=1
                                      WHERE fkc.constraint_object_id=fk.object_id
                                        AND pc.name=N'requestId' AND rc.name=N'requestId'
                                        AND rix.is_unique=1 AND rix.is_disabled=0
                                        AND rix.is_hypothetical=0
                                        AND (SELECT COUNT(*) FROM sys.index_columns kic
                                              WHERE kic.object_id=rix.object_id AND kic.index_id=rix.index_id
                                                AND kic.key_ordinal>0)=1))
       OR NOT EXISTS (SELECT 1 FROM sys.foreign_keys fk
                       WHERE fk.parent_object_id=@tableId AND fk.name=N'FK_RequestValidationRecords_ValidatedByUser'
                         AND fk.is_system_named=0
                         AND fk.referenced_object_id=OBJECT_ID(N'dbo.Users',N'U')
                         AND fk.delete_referential_action=0 AND fk.update_referential_action=0
                         AND fk.is_disabled=0 AND fk.is_not_trusted=0 AND fk.is_not_for_replication=0
                         AND (SELECT COUNT(*) FROM sys.foreign_key_columns fkc WHERE fkc.constraint_object_id=fk.object_id)=1
                         AND fk.key_index_id>0
                         AND EXISTS (SELECT 1 FROM sys.foreign_key_columns fkc
                                      JOIN sys.columns pc ON pc.object_id=fkc.parent_object_id AND pc.column_id=fkc.parent_column_id
                                      JOIN sys.columns rc ON rc.object_id=fkc.referenced_object_id AND rc.column_id=fkc.referenced_column_id
                                      JOIN sys.indexes rix ON rix.object_id=fk.referenced_object_id
                                                           AND rix.index_id=fk.key_index_id
                                      JOIN sys.index_columns ric ON ric.object_id=rix.object_id
                                                                AND ric.index_id=rix.index_id
                                                                AND ric.column_id=fkc.referenced_column_id
                                                                AND ric.key_ordinal=1
                                      WHERE fkc.constraint_object_id=fk.object_id
                                        AND pc.name=N'validatedByUserId' AND rc.name=N'userId'
                                        AND rix.is_unique=1 AND rix.is_disabled=0
                                        AND rix.is_hypothetical=0
                                        AND (SELECT COUNT(*) FROM sys.index_columns kic
                                              WHERE kic.object_id=rix.object_id AND kic.index_id=rix.index_id
                                                AND kic.key_ordinal>0)=1))
       OR (SELECT COUNT(*) FROM sys.check_constraints WHERE parent_object_id=@tableId) <> 2
       OR @stageCheck IS NULL
       OR @stageCheck <> N'DATALENGTHVALIDATIONSTAGE=DATALENGTH''INITIAL''ANDVALIDATIONSTAGECOLLATELATIN1_GENERAL_100_BIN2=''INITIAL''COLLATELATIN1_GENERAL_100_BIN2ORDATALENGTHVALIDATIONSTAGE=DATALENGTH''FINAL''ANDVALIDATIONSTAGECOLLATELATIN1_GENERAL_100_BIN2=''FINAL''COLLATELATIN1_GENERAL_100_BIN2'
       OR @resultCheck IS NULL
       OR @resultCheck <> N'DATALENGTHVALIDATIONRESULT=DATALENGTH''PASSED''ANDVALIDATIONRESULTCOLLATELATIN1_GENERAL_100_BIN2=''PASSED''COLLATELATIN1_GENERAL_100_BIN2ORDATALENGTHVALIDATIONRESULT=DATALENGTH''FAILED''ANDVALIDATIONRESULTCOLLATELATIN1_GENERAL_100_BIN2=''FAILED''COLLATELATIN1_GENERAL_100_BIN2'
       OR (SELECT COUNT(*) FROM sys.indexes WHERE object_id=@tableId AND index_id>0) <> 2
       OR EXISTS (SELECT 1 FROM sys.indexes WHERE object_id=@tableId AND index_id=0)
       OR (SELECT COUNT(*) FROM sys.partitions WHERE object_id=@tableId AND index_id>0) <> 2
       OR EXISTS (SELECT 1 FROM sys.partitions WHERE object_id=@tableId AND index_id=0)
       OR EXISTS (SELECT 1 FROM sys.partitions
                   WHERE object_id=@tableId AND index_id>0
                     AND (partition_number<>1 OR data_compression<>0))
       OR EXISTS (SELECT 1 FROM sys.indexes i
                   LEFT JOIN sys.filegroups fg ON fg.data_space_id=i.data_space_id
                   WHERE i.object_id=@tableId AND i.index_id>0
                     AND (fg.data_space_id IS NULL OR fg.is_default<>1
                          OR fg.data_space_id<>@defaultFilegroupId))
       OR NOT EXISTS (SELECT 1 FROM sys.indexes i
                       WHERE i.object_id=@tableId AND i.name=N'IX_RequestValidationRecords_Request_CheckedAt'
                         AND i.index_id=2 AND i.type=2 AND i.is_unique=0 AND i.is_disabled=0
                         AND i.is_hypothetical=0 AND i.has_filter=0 AND i.filter_definition IS NULL
                         AND i.fill_factor=0 AND i.is_padded=0 AND i.ignore_dup_key=0
                         AND i.allow_row_locks=1 AND i.allow_page_locks=1
                         AND i.optimize_for_sequential_key=0 AND i.suppress_dup_key_messages=0
                         AND i.is_primary_key=0 AND i.is_unique_constraint=0
                         AND i.compression_delay IS NULL
                         AND (SELECT COUNT(*) FROM sys.index_columns ic WHERE ic.object_id=i.object_id
                               AND ic.index_id=i.index_id)=3
                         AND EXISTS (SELECT 1 FROM sys.index_columns ic JOIN sys.columns c
                                      ON c.object_id=ic.object_id AND c.column_id=ic.column_id
                                      WHERE ic.object_id=i.object_id AND ic.index_id=i.index_id
                                        AND ic.key_ordinal=1 AND c.name=N'requestId'
                                        AND ic.is_descending_key=0)
                         AND EXISTS (SELECT 1 FROM sys.index_columns ic JOIN sys.columns c
                                      ON c.object_id=ic.object_id AND c.column_id=ic.column_id
                                      WHERE ic.object_id=i.object_id AND ic.index_id=i.index_id
                                        AND ic.key_ordinal=2 AND c.name=N'checkedAt'
                                        AND ic.is_descending_key=0)
                         AND EXISTS (SELECT 1 FROM sys.index_columns ic JOIN sys.columns c
                                      ON c.object_id=ic.object_id AND c.column_id=ic.column_id
                                      WHERE ic.object_id=i.object_id AND ic.index_id=i.index_id
                                        AND ic.key_ordinal=3 AND c.name=N'validationId'
                                        AND ic.is_descending_key=0))
       OR EXISTS (SELECT 1 FROM sys.foreign_keys WHERE referenced_object_id=@tableId)
       OR EXISTS (SELECT 1 FROM sys.triggers WHERE parent_id=@tableId)
       OR EXISTS (SELECT 1 FROM sys.sql_expression_dependencies
                   WHERE referenced_id=@tableId AND referencing_id<>@tableId)
       OR EXISTS (SELECT 1 FROM sys.change_tracking_tables WHERE object_id=@tableId)
       OR EXISTS (SELECT 1 FROM sys.tables WHERE object_id=@tableId AND is_tracked_by_cdc=1)
       OR EXISTS (SELECT 1 FROM sys.database_permissions WHERE class=1 AND major_id=@tableId)
       OR EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=1 AND major_id=@tableId)
       OR EXISTS (SELECT 1 FROM sys.security_predicates WHERE target_object_id=@tableId)
       OR EXISTS (SELECT 1 FROM sys.synonyms WHERE base_object_name LIKE N'%RequestValidationRecords%')
       OR EXISTS (SELECT 1 FROM sys.external_tables WHERE object_id=@tableId)
       OR EXISTS (SELECT 1 FROM sys.tables t
                   WHERE t.object_id=@tableId AND (t.filestream_data_space_id<>0
                     OR (t.lob_data_space_id<>0 AND t.lob_data_space_id<>@defaultFilegroupId)))
       /* SQL Server 2022 AUTO_DROP state can reflect database upgrade/default
          state; CREATE INDEX does not specify it. Require a classifiable value
          without assuming a fixed value for this index statistic. */
       OR NOT EXISTS (SELECT 1 FROM sys.indexes i
                       JOIN sys.stats s ON s.object_id=i.object_id
                                        AND s.stats_id=i.index_id AND s.name=i.name
                       WHERE i.object_id=@tableId AND i.name=N'PK_RequestValidationRecords'
                         AND i.index_id=1 AND i.is_primary_key=1
                         AND s.auto_created=0 AND s.user_created=0 AND s.has_filter=0
                         AND s.filter_definition IS NULL AND s.no_recompute=0
                         AND s.is_incremental=0 AND s.has_persisted_sample=0
                         AND s.is_temporary=0 AND s.stats_generation_method=0
                         AND s.auto_drop IS NOT NULL)
       OR NOT EXISTS (SELECT 1 FROM sys.indexes i
                       JOIN sys.stats s ON s.object_id=i.object_id
                                        AND s.stats_id=i.index_id AND s.name=i.name
                       WHERE i.object_id=@tableId AND i.name=N'IX_RequestValidationRecords_Request_CheckedAt'
                         AND i.index_id=2 AND s.auto_created=0 AND s.user_created=0 AND s.has_filter=0
                         AND s.filter_definition IS NULL AND s.no_recompute=0
                         AND s.is_incremental=0 AND s.has_persisted_sample=0
                         AND s.is_temporary=0 AND s.stats_generation_method=0
                         AND s.auto_drop IS NOT NULL)
       OR (SELECT COUNT(*) FROM sys.stats WHERE object_id=@tableId) <> 2
       OR EXISTS (SELECT 1 FROM sys.stats s
                   LEFT JOIN sys.indexes i ON i.object_id=s.object_id AND i.index_id=s.stats_id
                   WHERE s.object_id=@tableId
                     AND (s.stats_id NOT IN (1,2)
                          OR i.index_id IS NULL
                          OR s.name<>i.name
                          OR (s.stats_id=1 AND
                              (s.name<>N'PK_RequestValidationRecords'
                               OR i.name<>N'PK_RequestValidationRecords'
                               OR i.is_primary_key<>1))
                          OR (s.stats_id=2 AND
                              (s.name<>N'IX_RequestValidationRecords_Request_CheckedAt'
                               OR i.name<>N'IX_RequestValidationRecords_Request_CheckedAt'))
                          OR s.auto_created IS NULL OR s.auto_created<>0
                          OR s.user_created IS NULL OR s.user_created<>0
                          OR s.has_filter IS NULL OR s.has_filter<>0
                          OR s.filter_definition IS NOT NULL
                          OR s.no_recompute IS NULL OR s.no_recompute<>0
                          OR s.is_incremental IS NULL OR s.is_incremental<>0
                          OR s.has_persisted_sample IS NULL OR s.has_persisted_sample<>0
                          OR s.is_temporary IS NULL OR s.is_temporary<>0
                          OR s.stats_generation_method IS NULL OR s.stats_generation_method<>0
                          OR s.auto_drop IS NULL
                          OR (i.index_id IS NOT NULL AND
                              ((SELECT COUNT(*) FROM sys.stats_columns sc
                                 WHERE sc.object_id=s.object_id AND sc.stats_id=s.stats_id)
                               <> (SELECT COUNT(*) FROM sys.index_columns ic
                                    WHERE ic.object_id=i.object_id AND ic.index_id=i.index_id
                                      AND ic.key_ordinal>0)
                               OR EXISTS (SELECT 1 FROM sys.stats_columns sc
                                           WHERE sc.object_id=s.object_id AND sc.stats_id=s.stats_id
                                             AND NOT EXISTS (SELECT 1 FROM sys.index_columns ic
                                                              WHERE ic.object_id=i.object_id AND ic.index_id=i.index_id
                                                                AND ic.key_ordinal=sc.stats_column_id
                                                                AND ic.column_id=sc.column_id))))))
        THROW 58014, 'FAIL-CLOSED: table constraints/indexes differ or an additional trigger, dependency, permission, or extended property would be removed.', 1;

    IF EXISTS (SELECT 1 FROM dbo.RequestValidationRecords)
        THROW 58015, 'Rollback refused: validation history exists. Preserve/archive it under explicit approval before any removal.', 1;

    DROP TABLE dbo.RequestValidationRecords;
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
