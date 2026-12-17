/*
  UniCal migration 007 rollback — Availability Change effective start date
  REVIEW ONLY — DO NOT EXECUTE OR DEPLOY.
  Target for static catalog review: Microsoft SQL Server 2022 (16.x).
  Version-specific catalog properties are checked against the SQL Server 2022
  documentation. This statement is not live-server compatibility verification.

  Rollback never discards non-NULL effective dates. If data exists, obtain
  explicit archival/removal approval and preserve the values before revising
  this guarded draft. Deployed schema must be inspected before use.
*/
SET XACT_ABORT ON;
GO

DECLARE @rollbackExecutionApproved bit = 0;
IF @rollbackExecutionApproved <> 1
    THROW 57010, 'REVIEW ONLY: migration 007 rollback is not authorized for execution or deployment.', 1;
IF ISNULL(HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'VIEW DEFINITION'), 0) <> 1
    THROW 57010, 'FAIL-CLOSED: database VIEW DEFINITION is required to inspect column dependencies safely.', 1;

BEGIN TRY
    BEGIN TRANSACTION;

    IF OBJECT_ID(N'dbo.AvailabilityChangeRequests', N'U') IS NULL
        THROW 57011, 'FAIL-CLOSED: dbo.AvailabilityChangeRequests is absent or not a table.', 1;

    DECLARE @availabilityTableId int = OBJECT_ID(N'dbo.AvailabilityChangeRequests', N'U');
    IF NOT EXISTS (SELECT 1 FROM sys.columns
                    WHERE object_id = @availabilityTableId AND name = N'effectiveFromDate'
                      AND system_type_id = TYPE_ID(N'date') AND user_type_id = TYPE_ID(N'date')
                      AND max_length = 3 AND precision = 10 AND scale = 0
                      AND is_nullable = 1 AND collation_name IS NULL
                      AND default_object_id = 0 AND rule_object_id = 0
                      AND is_computed = 0 AND is_identity = 0 AND is_rowguidcol = 0
                      AND is_sparse = 0 AND is_column_set = 0 AND is_filestream = 0
                      AND is_masked = 0 AND is_hidden = 0 AND generated_always_type = 0
                      AND encryption_type IS NULL)
        THROW 57012, 'FAIL-CLOSED: effectiveFromDate is absent or is not a plain, ordinary nullable DATE column.', 1;

    IF EXISTS (SELECT 1 FROM dbo.AvailabilityChangeRequests WHERE effectiveFromDate IS NOT NULL)
        THROW 57013, 'Rollback refused: effective-date values exist. Obtain explicit archival/removal approval; no data was changed.', 1;

    /* DROP COLUMN is allowed only for a plainly classifiable ordinary table.
       Include heaps (index_id=0) as well as indexes when checking placement,
       partitioning, and compression. */
    IF ISNULL(TRY_CONVERT(int, PARSENAME(CONVERT(varchar(32), SERVERPROPERTY('ProductVersion')), 4)), 0) <> 16
        THROW 57014, 'FAIL-CLOSED: this static draft requires SQL Server 2022 (16.x) catalog metadata.', 1;

    IF EXISTS (SELECT 1 FROM sys.tables
                WHERE object_id=@availabilityTableId
                  AND (temporal_type<>0 OR history_table_id<>0
                       OR is_memory_optimized=1 OR is_filetable=1
                       OR is_tracked_by_cdc=1 OR is_replicated=1
                       OR is_merge_published=1 OR is_sync_tran_subscribed=1))
       OR EXISTS (SELECT 1 FROM sys.external_tables WHERE object_id=@availabilityTableId)
       OR EXISTS (SELECT 1 FROM sys.security_predicates WHERE target_object_id=@availabilityTableId)
       OR EXISTS (SELECT 1 FROM sys.change_tracking_tables WHERE object_id=@availabilityTableId)
       OR EXISTS (SELECT 1 FROM sys.fulltext_indexes WHERE object_id=@availabilityTableId)
        THROW 57014, 'FAIL-CLOSED: temporal, memory-optimized, FileTable, CDC, replication, external, or security-policy features are present.', 1;

    IF NOT EXISTS (SELECT 1 FROM sys.indexes
                    WHERE object_id=@availabilityTableId AND index_id IN (0,1))
       OR NOT EXISTS (SELECT 1 FROM sys.partitions
                       WHERE object_id=@availabilityTableId AND index_id IN (0,1))
       OR EXISTS (SELECT 1 FROM sys.indexes i
                   LEFT JOIN sys.data_spaces ds ON ds.data_space_id=i.data_space_id
                   WHERE i.object_id=@availabilityTableId AND i.index_id>=0
                     AND (ds.data_space_id IS NULL OR ds.type<>N'FG'))
       OR EXISTS (SELECT 1 FROM sys.partitions
                   WHERE object_id=@availabilityTableId AND index_id>=0
                     AND (partition_number<>1 OR data_compression<>0))
        THROW 57014, 'FAIL-CLOSED: heap/index placement is partitioned, compressed, or cannot be classified as a filegroup.', 1;

    BEGIN
        DECLARE @hasXmlCompression bit = NULL;
        EXEC sys.sp_executesql
            N'SELECT @hasCompressionOut=CASE WHEN EXISTS
                (SELECT 1 FROM sys.partitions WHERE object_id=@objectId AND index_id>=0
                  AND (xml_compression IS NULL OR xml_compression<>0)) THEN 1 ELSE 0 END;',
            N'@objectId int, @hasCompressionOut bit OUTPUT',
            @objectId=@availabilityTableId, @hasCompressionOut=@hasXmlCompression OUTPUT;
        IF @hasXmlCompression IS NULL OR @hasXmlCompression<>0
            THROW 57014, 'FAIL-CLOSED: XML compression is enabled or could not be classified.', 1;
    END;

    BEGIN
        DECLARE @ledgerType int = NULL;
        EXEC sys.sp_executesql
            N'SELECT @typeOut=ledger_type FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @typeOut int OUTPUT',
            @objectId=@availabilityTableId, @typeOut=@ledgerType OUTPUT;
        IF @ledgerType IS NULL OR @ledgerType<>0
            THROW 57014, 'FAIL-CLOSED: ledger metadata is nonzero or could not be classified.', 1;
    END;
    BEGIN
        DECLARE @ledgerViewId int = NULL;
        EXEC sys.sp_executesql
            N'SELECT @viewOut=ledger_view_id FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @viewOut int OUTPUT',
            @objectId=@availabilityTableId, @viewOut=@ledgerViewId OUTPUT;
        IF @ledgerViewId IS NOT NULL
            THROW 57014, 'FAIL-CLOSED: table is associated with a ledger view.', 1;
    END;
    BEGIN
        DECLARE @droppedLedger bit = NULL;
        EXEC sys.sp_executesql
            N'SELECT @droppedOut=is_dropped_ledger_table FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @droppedOut bit OUTPUT',
            @objectId=@availabilityTableId, @droppedOut=@droppedLedger OUTPUT;
        IF @droppedLedger IS NULL OR @droppedLedger<>0
            THROW 57014, 'FAIL-CLOSED: dropped-ledger metadata is nonzero or could not be classified.', 1;
    END;
    BEGIN
        DECLARE @isNode bit = NULL, @isEdge bit = NULL;
        EXEC sys.sp_executesql
            N'SELECT @nodeOut=is_node, @edgeOut=is_edge FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @nodeOut bit OUTPUT, @edgeOut bit OUTPUT',
            @objectId=@availabilityTableId, @nodeOut=@isNode OUTPUT, @edgeOut=@isEdge OUTPUT;
        IF @isNode IS NULL OR @isEdge IS NULL OR @isNode<>0 OR @isEdge<>0
            THROW 57014, 'FAIL-CLOSED: graph metadata is nonzero or could not be classified.', 1;
    END;
    BEGIN
        DECLARE @remoteArchive bit = NULL;
        EXEC sys.sp_executesql
            N'SELECT @archiveOut=is_remote_data_archive_enabled FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @archiveOut bit OUTPUT',
            @objectId=@availabilityTableId, @archiveOut=@remoteArchive OUTPUT;
        IF @remoteArchive IS NULL OR @remoteArchive<>0
            THROW 57014, 'FAIL-CLOSED: remote-archive metadata is enabled or could not be classified.', 1;
    END;

    DECLARE @effectiveFromDateColumnId int =
        (SELECT column_id FROM sys.columns WHERE object_id = @availabilityTableId AND name = N'effectiveFromDate');

    /* CHECK definitions are inspected textually as well as by parent_column_id:
       table-level checks commonly have parent_column_id=0. Any reference found
       (including an expression that cannot be safely classified) blocks DROP. */
    IF EXISTS (SELECT 1 FROM sys.default_constraints dc
                JOIN sys.columns c ON c.object_id = dc.parent_object_id AND c.column_id = dc.parent_column_id
                WHERE dc.parent_object_id = @availabilityTableId AND c.name = N'effectiveFromDate')
       OR EXISTS (SELECT 1 FROM sys.check_constraints cc
                   WHERE cc.parent_object_id = @availabilityTableId
                     AND (cc.definition IS NULL
                          OR cc.parent_column_id = @effectiveFromDateColumnId
                          OR CHARINDEX(N'effectiveFromDate', cc.definition COLLATE Latin1_General_100_CI_AS) > 0))
       OR EXISTS (SELECT 1 FROM sys.index_columns ic
                   WHERE ic.object_id = @availabilityTableId
                     AND ic.column_id = @effectiveFromDateColumnId)
       OR EXISTS (SELECT 1 FROM sys.stats s
                   JOIN sys.stats_columns sc ON sc.object_id=s.object_id AND sc.stats_id=s.stats_id
                   WHERE s.object_id=@availabilityTableId
                     AND sc.column_id=@effectiveFromDateColumnId)
       OR EXISTS (SELECT 1 FROM sys.stats s
                   WHERE s.object_id=@availabilityTableId AND s.has_filter=1
                     AND (s.filter_definition IS NULL
                          OR CHARINDEX(N'effectiveFromDate', s.filter_definition COLLATE Latin1_General_100_CI_AS) > 0))
       OR EXISTS (SELECT 1 FROM sys.foreign_key_columns fkc
                   WHERE (fkc.parent_object_id = @availabilityTableId AND fkc.parent_column_id = @effectiveFromDateColumnId)
                      OR (fkc.referenced_object_id = @availabilityTableId AND fkc.referenced_column_id = @effectiveFromDateColumnId))
       OR EXISTS (SELECT 1 FROM sys.triggers tr WHERE tr.parent_id = @availabilityTableId)
       OR EXISTS (SELECT 1 FROM sys.extended_properties ep
                   WHERE ep.class = 1 AND ep.major_id = @availabilityTableId
                     AND ep.minor_id = @effectiveFromDateColumnId)
       OR EXISTS (SELECT 1 FROM sys.database_permissions dp
                   WHERE dp.class=1 AND dp.major_id=@availabilityTableId
                     AND dp.minor_id IN (0, @effectiveFromDateColumnId))
       OR EXISTS (SELECT 1 FROM sys.security_predicates sp
                   WHERE sp.target_object_id = @availabilityTableId)
       OR EXISTS (SELECT 1 FROM sys.sql_expression_dependencies d
                   WHERE d.referenced_id = @availabilityTableId
                     AND (d.referenced_minor_id IS NULL OR d.referenced_minor_id = 0
                          OR d.referenced_minor_id = @effectiveFromDateColumnId))
        THROW 57014, 'Rollback refused: a constraint, index, statistic, foreign key, trigger, or module dependency references the column or cannot be safely classified.', 1;

    ALTER TABLE dbo.AvailabilityChangeRequests DROP COLUMN effectiveFromDate;
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
