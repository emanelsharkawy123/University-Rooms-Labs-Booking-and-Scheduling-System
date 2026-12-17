/*
  UniCal migration 009 — Availability Change effective start date (SQL Server 17)
  REVIEW ONLY — DO NOT EXECUTE OR DEPLOY.

  Approved schema delta: add exactly dbo.AvailabilityChangeRequests.effectiveFromDate
  as DATE NULL. Existing rows remain unchanged; their new column value is NULL.
  Do not infer, backfill, or copy values from dbo.SessionRequests.effectiveFromDate.
  No defaults, indexes, constraints, triggers, or other objects are added.

  Target version guard: SQL Server major version 17. This script is still only a
  review draft and is not live-server compatibility certification. Deployment
  requires separate explicit authorization and review of the actual target.
  The review-only guard below is intentionally hard-coded off. Keep it off.

  Rollback SQL is included as a block comment at the end and is also review-only.
*/
SET NOCOUNT ON;
SET XACT_ABORT ON;

DECLARE @migrationExecutionApproved bit = 0;
IF @migrationExecutionApproved <> 1
    THROW 59000, 'REVIEW ONLY: migration 009 is not authorized for execution or deployment.', 1;

IF DB_NAME() <> N'UniCalDB'
    THROW 59001, 'FAIL-CLOSED: current database is not UniCalDB.', 1;

IF COALESCE(CONVERT(nvarchar(128), SERVERPROPERTY('ServerName')), N'') <> N'DESKTOP-72GMMD4'
   OR SERVERPROPERTY('InstanceName') IS NOT NULL
    THROW 59010, 'FAIL-CLOSED: connected SQL Server is not the confirmed DESKTOP-72GMMD4 default instance.', 1;

DECLARE @serverMajorVersion int = TRY_CONVERT(int, SERVERPROPERTY('ProductMajorVersion'));
IF @serverMajorVersion IS NULL OR @serverMajorVersion <> 17
    THROW 59002, 'FAIL-CLOSED: migration 009 is reviewed only for SQL Server major version 17.', 1;

IF ISNULL(HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'VIEW DEFINITION'), 0) <> 1
    THROW 59003, 'FAIL-CLOSED: database VIEW DEFINITION is required to classify the target table.', 1;

BEGIN TRY
    BEGIN TRANSACTION;

    IF OBJECT_ID(N'dbo.AvailabilityChangeRequests', N'U') IS NULL
        THROW 59004, 'FAIL-CLOSED: dbo.AvailabilityChangeRequests is absent or not a user table.', 1;

    DECLARE @targetTableId int = OBJECT_ID(N'dbo.AvailabilityChangeRequests', N'U');

    IF EXISTS (SELECT 1 FROM sys.change_tracking_tables
                WHERE object_id = @targetTableId)
        THROW 59012, 'FAIL-CLOSED: dbo.AvailabilityChangeRequests has SQL Server Change Tracking enabled; review its dependencies before migration.', 1;

    IF EXISTS (SELECT 1 FROM sys.tables
                WHERE object_id = @targetTableId
                  AND (temporal_type IS NULL OR temporal_type <> 0
                       OR history_table_id IS NOT NULL
                       OR is_memory_optimized IS NULL OR is_memory_optimized <> 0
                       OR is_filetable IS NULL OR is_filetable <> 0
                       OR is_tracked_by_cdc IS NULL OR is_tracked_by_cdc <> 0
                       OR is_replicated IS NULL OR is_replicated <> 0
                       OR is_merge_published IS NULL OR is_merge_published <> 0
                       OR is_sync_tran_subscribed IS NULL OR is_sync_tran_subscribed <> 0
                       OR ledger_type IS NULL OR ledger_type <> 0 OR ledger_view_id IS NOT NULL
                       OR is_dropped_ledger_table IS NULL OR is_dropped_ledger_table <> 0
                       OR is_node IS NULL OR is_node <> 0 OR is_edge IS NULL OR is_edge <> 0
                       OR is_remote_data_archive_enabled IS NULL OR is_remote_data_archive_enabled <> 0))
       OR EXISTS (SELECT 1 FROM sys.external_tables WHERE object_id = @targetTableId)
       OR EXISTS (SELECT 1 FROM sys.security_predicates WHERE target_object_id = @targetTableId)
        THROW 59005, 'FAIL-CLOSED: target table has temporal, memory-optimized, FileTable, CDC, replication, ledger, graph, remote-archive, external-table, or security-policy features.', 1;

    IF NOT EXISTS (SELECT 1 FROM sys.indexes
                    WHERE object_id = @targetTableId AND index_id IN (0, 1))
       OR NOT EXISTS (SELECT 1 FROM sys.partitions
                       WHERE object_id = @targetTableId AND index_id IN (0, 1))
       OR EXISTS (SELECT 1 FROM sys.indexes i
                   LEFT JOIN sys.data_spaces ds ON ds.data_space_id = i.data_space_id
                   WHERE i.object_id = @targetTableId AND i.index_id >= 0
                     AND (ds.data_space_id IS NULL OR ds.type <> N'FG'))
       OR EXISTS (SELECT 1 FROM sys.partitions
                   WHERE object_id = @targetTableId AND index_id >= 0
                     AND (partition_number <> 1 OR data_compression IS NULL OR data_compression <> 0
                          OR xml_compression IS NULL OR xml_compression <> 0))
        THROW 59006, 'FAIL-CLOSED: target table heap/index layout is partitioned, compressed, or cannot be classified on a filegroup.', 1;

    IF (SELECT COUNT(*) FROM sys.columns WHERE object_id = @targetTableId) <> 2
        THROW 59011, 'FAIL-CLOSED: dbo.AvailabilityChangeRequests must contain exactly the two reviewed columns before migration.', 1;

    DECLARE @requestIdColumnId int, @availabilityIdColumnId int;
    SELECT @requestIdColumnId = column_id
      FROM sys.columns
     WHERE object_id = @targetTableId AND name = N'requestId'
       AND system_type_id = TYPE_ID(N'int') AND user_type_id = TYPE_ID(N'int')
       AND is_nullable = 0;
    SELECT @availabilityIdColumnId = column_id
      FROM sys.columns
     WHERE object_id = @targetTableId AND name = N'availabilityId'
       AND system_type_id = TYPE_ID(N'int') AND user_type_id = TYPE_ID(N'int')
       AND is_nullable = 1;
    IF @requestIdColumnId IS NULL OR @availabilityIdColumnId IS NULL
        THROW 59007, 'FAIL-CLOSED: expected requestId int NOT NULL and availabilityId int NULL columns were not verified.', 1;

    IF NOT EXISTS (SELECT 1 FROM sys.key_constraints kc
                    JOIN sys.indexes i ON i.object_id = kc.parent_object_id
                                      AND i.index_id = kc.unique_index_id
                    WHERE kc.parent_object_id = @targetTableId AND kc.type = N'PK'
                      AND i.is_disabled = 0 AND i.is_hypothetical = 0
                      AND (SELECT COUNT(*) FROM sys.index_columns ic
                            WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id
                              AND ic.key_ordinal > 0) = 1
                      AND EXISTS (SELECT 1 FROM sys.index_columns ic
                                   WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id
                                     AND ic.column_id = @requestIdColumnId
                                     AND ic.key_ordinal = 1))
        THROW 59008, 'FAIL-CLOSED: requestId is not verified as the single-column primary key.', 1;

    IF EXISTS (SELECT 1 FROM sys.columns
                WHERE object_id = @targetTableId AND name = N'effectiveFromDate')
        THROW 59009, 'FAIL-CLOSED: effectiveFromDate already exists; inspect its exact definition and migration state.', 1;

    /* The sole schema change. No row values are updated and no date is inferred. */
    ALTER TABLE dbo.AvailabilityChangeRequests
        ADD effectiveFromDate date NULL;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;

/*
  ROLLBACK PROCEDURE — REVIEW ONLY; NOT EXECUTABLE WHILE COMMENTED.
  Do not extract/run without separate approval. It refuses to drop the column
  unless it is a plain nullable DATE, all values are NULL, and catalog checks
  show no dependent database objects. Manually inspect dynamic SQL and external
  application dependencies before any separately authorized rollback.

  SET NOCOUNT ON;
  SET XACT_ABORT ON;
  DECLARE @rollbackExecutionApproved bit = 0;
  IF @rollbackExecutionApproved <> 1
      THROW 59100, 'REVIEW ONLY: migration 009 rollback is not authorized.', 1;
  IF DB_NAME() <> N'UniCalDB'
      THROW 59101, 'FAIL-CLOSED: current database is not UniCalDB.', 1;
  IF COALESCE(CONVERT(nvarchar(128), SERVERPROPERTY('ServerName')), N'') <> N'DESKTOP-72GMMD4'
     OR SERVERPROPERTY('InstanceName') IS NOT NULL
      THROW 59108, 'FAIL-CLOSED: connected SQL Server is not the confirmed DESKTOP-72GMMD4 default instance.', 1;
  DECLARE @rollbackServerMajorVersion int = TRY_CONVERT(int, SERVERPROPERTY('ProductMajorVersion'));
  IF @rollbackServerMajorVersion IS NULL OR @rollbackServerMajorVersion <> 17
      THROW 59102, 'FAIL-CLOSED: rollback is reviewed only for SQL Server major version 17.', 1;
  IF ISNULL(HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'VIEW DEFINITION'), 0) <> 1
      THROW 59103, 'FAIL-CLOSED: database VIEW DEFINITION is required.', 1;

  BEGIN TRY
      BEGIN TRANSACTION;
      DECLARE @targetTableId int = OBJECT_ID(N'dbo.AvailabilityChangeRequests', N'U');
      IF @targetTableId IS NULL
          THROW 59104, 'FAIL-CLOSED: dbo.AvailabilityChangeRequests is absent.', 1;

      IF EXISTS (SELECT 1 FROM sys.change_tracking_tables
                  WHERE object_id = @targetTableId)
          THROW 59109, 'FAIL-CLOSED: dbo.AvailabilityChangeRequests has SQL Server Change Tracking enabled; review its dependencies before rollback.', 1;

      DECLARE @effectiveDateColumnId int;
      SELECT @effectiveDateColumnId = column_id
        FROM sys.columns
       WHERE object_id = @targetTableId AND name = N'effectiveFromDate'
         AND system_type_id = TYPE_ID(N'date') AND user_type_id = TYPE_ID(N'date')
         AND max_length = 3 AND precision = 10 AND scale = 0
         AND is_nullable = 1 AND collation_name IS NULL AND default_object_id = 0
         AND rule_object_id = 0 AND is_computed = 0 AND is_identity = 0
         AND is_rowguidcol = 0 AND is_sparse = 0 AND is_column_set = 0
         AND is_filestream = 0 AND is_masked = 0 AND is_hidden = 0
         AND generated_always_type = 0 AND encryption_type IS NULL;
      IF @effectiveDateColumnId IS NULL
          THROW 59105, 'FAIL-CLOSED: effectiveFromDate is absent or not a plain nullable DATE.', 1;

      IF EXISTS (SELECT 1 FROM dbo.AvailabilityChangeRequests
                  WHERE effectiveFromDate IS NOT NULL)
          THROW 59106, 'Rollback refused: non-NULL dates exist; preserve them and do not drop the column.', 1;

      IF EXISTS (SELECT 1 FROM sys.default_constraints dc
                  WHERE dc.parent_object_id = @targetTableId
                    AND dc.parent_column_id = @effectiveDateColumnId)
         OR EXISTS (SELECT 1 FROM sys.check_constraints cc
                     WHERE cc.parent_object_id = @targetTableId
                       AND (cc.parent_column_id = @effectiveDateColumnId
                            OR cc.definition IS NULL
                            OR CHARINDEX(N'effectiveFromDate', cc.definition COLLATE Latin1_General_100_CI_AS) > 0))
         OR EXISTS (SELECT 1 FROM sys.index_columns ic
                     WHERE ic.object_id = @targetTableId AND ic.column_id = @effectiveDateColumnId)
         OR EXISTS (SELECT 1 FROM sys.fulltext_index_columns fic
                     WHERE fic.object_id = @targetTableId AND fic.column_id = @effectiveDateColumnId)
         OR EXISTS (SELECT 1 FROM sys.stats_columns sc
                     WHERE sc.object_id = @targetTableId AND sc.column_id = @effectiveDateColumnId)
         OR EXISTS (SELECT 1 FROM sys.stats s
                     WHERE s.object_id = @targetTableId AND s.has_filter = 1
                       AND (s.filter_definition IS NULL
                            OR CHARINDEX(N'effectiveFromDate', s.filter_definition COLLATE Latin1_General_100_CI_AS) > 0))
         OR EXISTS (SELECT 1 FROM sys.foreign_key_columns fkc
                     WHERE (fkc.parent_object_id = @targetTableId
                            AND fkc.parent_column_id = @effectiveDateColumnId)
                        OR (fkc.referenced_object_id = @targetTableId
                            AND fkc.referenced_column_id = @effectiveDateColumnId))
         OR EXISTS (SELECT 1 FROM sys.triggers tr WHERE tr.parent_id = @targetTableId)
         OR EXISTS (SELECT 1 FROM sys.extended_properties ep
                     WHERE ep.class = 1 AND ep.major_id = @targetTableId
                       AND ep.minor_id = @effectiveDateColumnId)
         OR EXISTS (SELECT 1 FROM sys.database_permissions dp
                     WHERE dp.class = 1 AND dp.major_id = @targetTableId
                       AND dp.minor_id IN (0, @effectiveDateColumnId))
         OR EXISTS (SELECT 1 FROM sys.security_predicates sp
                     WHERE sp.target_object_id = @targetTableId)
         OR EXISTS (SELECT 1 FROM sys.sql_expression_dependencies d
                     WHERE d.referenced_id = @targetTableId
                       AND (d.referenced_minor_id IS NULL OR d.referenced_minor_id = 0
                            OR d.referenced_minor_id = @effectiveDateColumnId))
          THROW 59107, 'Rollback refused: a dependency exists or cannot be safely classified.', 1;

      ALTER TABLE dbo.AvailabilityChangeRequests DROP COLUMN effectiveFromDate;
      COMMIT TRANSACTION;
  END TRY
  BEGIN CATCH
      IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
      THROW;
  END CATCH;
*/
