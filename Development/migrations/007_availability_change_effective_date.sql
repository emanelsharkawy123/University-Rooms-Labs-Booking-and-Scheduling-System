/*
  UniCal migration 007 — Availability Change effective start date
  REVIEW ONLY — DO NOT EXECUTE OR DEPLOY.
  Target for static catalog review: Microsoft SQL Server 2022 (16.x).
  Version-specific catalog properties are checked against the SQL Server 2022
  documentation. This statement is not live-server compatibility verification.

  This draft does not assume the deployed database matches the checked-in
  migrations. No historical value is inferred or backfilled. The current
  AvailabilityChangeRequest Java model and repository do not yet read or write
  effectiveFromDate; coordinate an application change before relying on it.
  Deployment requires a separately authorized live-schema inventory.
*/
SET XACT_ABORT ON;
GO

/* Hard stop until a separately reviewed deployment copy is authorized. */
DECLARE @migrationExecutionApproved bit = 0;
IF @migrationExecutionApproved <> 1
    THROW 57000, 'REVIEW ONLY: migration 007 is not authorized for execution or deployment.', 1;
IF ISNULL(HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'VIEW DEFINITION'), 0) <> 1
    THROW 57000, 'FAIL-CLOSED: database VIEW DEFINITION is required to classify the target table safely.', 1;

BEGIN TRY
    BEGIN TRANSACTION;

    IF OBJECT_ID(N'dbo.AvailabilityChangeRequests', N'U') IS NULL
        THROW 57001, 'FAIL-CLOSED: dbo.AvailabilityChangeRequests is absent or not a table; inspect the deployed schema.', 1;

    DECLARE @availabilityTableId int = OBJECT_ID(N'dbo.AvailabilityChangeRequests', N'U');
    IF EXISTS (SELECT 1 FROM sys.tables
                WHERE object_id = @availabilityTableId
                  AND (temporal_type <> 0 OR history_table_id <> 0
                       OR is_memory_optimized = 1 OR is_filetable = 1
                       OR is_tracked_by_cdc = 1 OR is_replicated = 1
                       OR is_merge_published = 1 OR is_sync_tran_subscribed = 1))
       OR EXISTS (SELECT 1 FROM sys.external_tables WHERE object_id = @availabilityTableId)
       OR EXISTS (SELECT 1 FROM sys.security_predicates WHERE target_object_id = @availabilityTableId)
        THROW 57001, 'FAIL-CLOSED: target availability table has temporal, memory-optimized, FileTable, CDC, replication, external, or security-policy features.', 1;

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
        THROW 57001, 'FAIL-CLOSED: target availability heap/index layout is partitioned, compressed, or not on a classifiable filegroup.', 1;

    /* XML compression is a separate partition property on SQL Server 2022+. */
    /* This draft targets SQL Server 2022 (16.x); do not infer catalog shape
       from COL_LENGTH on a system catalog view. */
    IF ISNULL(TRY_CONVERT(int, PARSENAME(CONVERT(varchar(32), SERVERPROPERTY('ProductVersion')), 4)), 0) <> 16
        THROW 57001, 'FAIL-CLOSED: this static draft requires SQL Server 2022 (16.x) catalog metadata.', 1;
    BEGIN
        DECLARE @hasXmlCompression bit = NULL;
        EXEC sys.sp_executesql
            N'SELECT @hasCompressionOut=CASE WHEN EXISTS
                (SELECT 1 FROM sys.partitions WHERE object_id=@objectId AND index_id>=0
                  AND (xml_compression IS NULL OR xml_compression<>0)) THEN 1 ELSE 0 END;',
            N'@objectId int, @hasCompressionOut bit OUTPUT',
            @objectId=@availabilityTableId, @hasCompressionOut=@hasXmlCompression OUTPUT;
        IF @hasXmlCompression IS NULL OR @hasXmlCompression<>0
            THROW 57001, 'FAIL-CLOSED: XML compression is enabled or could not be classified.', 1;
    END;

    BEGIN
        DECLARE @ledgerType int = NULL;
        EXEC sys.sp_executesql
            N'SELECT @typeOut=ledger_type FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @typeOut int OUTPUT',
            @objectId=@availabilityTableId, @typeOut=@ledgerType OUTPUT;
        IF @ledgerType IS NULL OR @ledgerType <> 0
            THROW 57001, 'FAIL-CLOSED: target availability table is ledger-enabled or ledger metadata could not be classified.', 1;
    END;
    BEGIN
        DECLARE @ledgerViewId int = NULL;
        EXEC sys.sp_executesql
            N'SELECT @viewOut=ledger_view_id FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @viewOut int OUTPUT',
            @objectId=@availabilityTableId, @viewOut=@ledgerViewId OUTPUT;
        IF @ledgerViewId IS NOT NULL
            THROW 57001, 'FAIL-CLOSED: target availability table is associated with a ledger view.', 1;
    END;
    BEGIN
        DECLARE @isDroppedLedgerTable bit = NULL;
        EXEC sys.sp_executesql
            N'SELECT @droppedOut=is_dropped_ledger_table FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @droppedOut bit OUTPUT',
            @objectId=@availabilityTableId, @droppedOut=@isDroppedLedgerTable OUTPUT;
        IF @isDroppedLedgerTable IS NULL OR @isDroppedLedgerTable<>0
            THROW 57001, 'FAIL-CLOSED: dropped-ledger metadata is nonzero or could not be classified.', 1;
    END;
    BEGIN
        DECLARE @isNode bit = NULL, @isEdge bit = NULL;
        EXEC sys.sp_executesql
            N'SELECT @nodeOut=is_node, @edgeOut=is_edge FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @nodeOut bit OUTPUT, @edgeOut bit OUTPUT',
            @objectId=@availabilityTableId, @nodeOut=@isNode OUTPUT, @edgeOut=@isEdge OUTPUT;
        IF @isNode IS NULL OR @isEdge IS NULL OR @isNode<>0 OR @isEdge<>0
            THROW 57001, 'FAIL-CLOSED: graph-table metadata is nonzero or could not be classified.', 1;
    END;
    BEGIN
        DECLARE @remoteArchiveEnabled bit = NULL;
        EXEC sys.sp_executesql
            N'SELECT @archiveOut=is_remote_data_archive_enabled FROM sys.tables WHERE object_id=@objectId;',
            N'@objectId int, @archiveOut bit OUTPUT',
            @objectId=@availabilityTableId, @archiveOut=@remoteArchiveEnabled OUTPUT;
        IF @remoteArchiveEnabled IS NULL OR @remoteArchiveEnabled<>0
            THROW 57001, 'FAIL-CLOSED: remote-archive metadata is enabled or could not be classified.', 1;
    END;
    DECLARE @requestIdColumnId int, @availabilityIdColumnId int;
    SELECT @requestIdColumnId = column_id
      FROM sys.columns
     WHERE object_id = @availabilityTableId AND name = N'requestId'
       AND system_type_id = TYPE_ID(N'int') AND user_type_id = TYPE_ID(N'int') AND is_nullable = 0;
    SELECT @availabilityIdColumnId = column_id
      FROM sys.columns
     WHERE object_id = @availabilityTableId AND name = N'availabilityId'
       AND system_type_id = TYPE_ID(N'int') AND user_type_id = TYPE_ID(N'int') AND is_nullable = 1;
    IF @requestIdColumnId IS NULL OR @availabilityIdColumnId IS NULL
        THROW 57002, 'FAIL-CLOSED: expected NOT NULL int requestId and nullable int availabilityId are absent or unexpectedly defined.', 1;

    IF EXISTS (SELECT 1 FROM sys.columns
                WHERE object_id = @availabilityTableId AND name = N'effectiveFromDate')
    BEGIN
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
            THROW 57003, 'FAIL-CLOSED: effectiveFromDate exists but is not a plain, ordinary nullable DATE column.', 1;
        PRINT 'Compatible dbo.AvailabilityChangeRequests.effectiveFromDate already exists; no change made.';
    END
    ELSE
    BEGIN
        ALTER TABLE dbo.AvailabilityChangeRequests
            ADD effectiveFromDate date NULL;
        PRINT 'Added nullable effectiveFromDate. Existing requests remain NULL; no backfill was performed.';
    END;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
