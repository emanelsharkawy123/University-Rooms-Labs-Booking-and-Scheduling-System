/*
  Rollback draft for 003_prevent_membership_date_overlap.sql.
  Review only. Before running, stop membership writes. Dropping this trigger
  removes database-level protection of an approved rule; prefer a corrected
  forward migration. Stop membership writes before execution. The index is
  removed only if its expected keys and included endDate column match.
*/
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
BEGIN TRY
    BEGIN TRANSACTION;

    IF OBJECT_ID(N'dbo.TR_StudentGroupMembership_PreventOverlap', N'TR') IS NULL
        THROW 53101, 'The proposed membership-overlap trigger was not found.', 1;
    DECLARE @installedDefinition nvarchar(max);
    DECLARE @expectedInstalledTriggerHash varbinary(32) = NULL;
    SELECT @installedDefinition = definition
    FROM sys.sql_modules
    WHERE object_id = OBJECT_ID(N'dbo.TR_StudentGroupMembership_PreventOverlap', N'TR');
    IF @installedDefinition IS NULL OR @expectedInstalledTriggerHash IS NULL
        THROW 53106, 'Capture and review the installed trigger definition before rollback.', 1;
    IF HASHBYTES('SHA2_256', CONVERT(varbinary(max), @installedDefinition)) <> @expectedInstalledTriggerHash
        THROW 53107, 'Installed trigger hash differs from the reviewed migration; rollback stopped.', 1;
    IF EXISTS (SELECT 1 FROM sys.triggers
               WHERE object_id = OBJECT_ID(N'dbo.TR_StudentGroupMembership_PreventOverlap', N'TR')
                 AND (is_disabled = 1 OR is_instead_of_trigger = 1))
       OR NOT EXISTS (SELECT 1 FROM sys.trigger_events
                      WHERE object_id = OBJECT_ID(N'dbo.TR_StudentGroupMembership_PreventOverlap', N'TR')
                        AND type_desc = N'INSERT')
       OR NOT EXISTS (SELECT 1 FROM sys.trigger_events
                      WHERE object_id = OBJECT_ID(N'dbo.TR_StudentGroupMembership_PreventOverlap', N'TR')
                        AND type_desc = N'UPDATE')
       OR (SELECT COUNT(*) FROM sys.trigger_events
           WHERE object_id = OBJECT_ID(N'dbo.TR_StudentGroupMembership_PreventOverlap', N'TR')) <> 2
        THROW 53108, 'Installed membership trigger must be enabled, AFTER, and have exactly INSERT and UPDATE events.', 1;
    IF NOT EXISTS (
        SELECT 1
        FROM sys.indexes i
        WHERE i.object_id = OBJECT_ID(N'dbo.StudentGroupMembership')
          AND i.name = N'IX_StudentGroupMembership_OverlapCheck'
          AND i.is_unique = 0 AND i.is_disabled = 0
          AND i.has_filter = 0 AND i.type = 2
    )
        THROW 53102, 'The proposed membership-supporting index is missing or differs from baseline.', 1;
    DECLARE @overlapIndexId int = INDEXPROPERTY(
        OBJECT_ID(N'dbo.StudentGroupMembership'),
        N'IX_StudentGroupMembership_OverlapCheck', N'IndexId'
    );
    IF @overlapIndexId IS NULL
       OR (SELECT COUNT(*) FROM sys.index_columns
           WHERE object_id = OBJECT_ID(N'dbo.StudentGroupMembership')
             AND index_id = @overlapIndexId AND key_ordinal > 0) <> 4
       OR (SELECT COUNT(*) FROM sys.index_columns
           WHERE object_id = OBJECT_ID(N'dbo.StudentGroupMembership')
             AND index_id = @overlapIndexId AND is_included_column = 1) <> 1
       OR NOT EXISTS (SELECT 1 FROM sys.index_columns ic JOIN sys.columns c
                      ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                      WHERE ic.object_id = OBJECT_ID(N'dbo.StudentGroupMembership')
                        AND ic.index_id = @overlapIndexId AND ic.key_ordinal = 1
                        AND ic.is_descending_key = 0
                        AND c.name = N'studentId')
       OR NOT EXISTS (SELECT 1 FROM sys.index_columns ic JOIN sys.columns c
                      ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                      WHERE ic.object_id = OBJECT_ID(N'dbo.StudentGroupMembership')
                        AND ic.index_id = @overlapIndexId AND ic.key_ordinal = 2
                        AND ic.is_descending_key = 0
                        AND c.name = N'semesterId')
       OR NOT EXISTS (SELECT 1 FROM sys.index_columns ic JOIN sys.columns c
                      ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                      WHERE ic.object_id = OBJECT_ID(N'dbo.StudentGroupMembership')
                        AND ic.index_id = @overlapIndexId AND ic.key_ordinal = 3
                        AND ic.is_descending_key = 0
                        AND c.name = N'isActive')
       OR NOT EXISTS (SELECT 1 FROM sys.index_columns ic JOIN sys.columns c
                      ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                      WHERE ic.object_id = OBJECT_ID(N'dbo.StudentGroupMembership')
                        AND ic.index_id = @overlapIndexId AND ic.key_ordinal = 4
                        AND ic.is_descending_key = 0
                        AND c.name = N'startDate')
       OR NOT EXISTS (SELECT 1 FROM sys.index_columns ic JOIN sys.columns c
                      ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                      WHERE ic.object_id = OBJECT_ID(N'dbo.StudentGroupMembership')
                        AND ic.index_id = @overlapIndexId AND ic.is_included_column = 1
                        AND c.name = N'endDate')
        THROW 53103, 'The membership index definition differs from this migration; rollback stopped.', 1;
    IF CHARINDEX(N'UniCal.Membership.',
                 OBJECT_DEFINITION(OBJECT_ID(N'dbo.TR_StudentGroupMembership_PreventOverlap', N'TR'))) = 0
        THROW 53104, 'Trigger definition does not match this migration; rollback stopped.', 1;

    DECLARE @rowCount bigint;
    SELECT @rowCount = COUNT_BIG(*)
    FROM dbo.StudentGroupMembership WITH (TABLOCKX, HOLDLOCK);

    IF EXISTS (
        SELECT 1
        FROM dbo.StudentGroupMembership a WITH (UPDLOCK, HOLDLOCK)
        JOIN dbo.StudentGroupMembership b WITH (UPDLOCK, HOLDLOCK)
          ON a.studentId = b.studentId
         AND a.semesterId = b.semesterId
         AND a.membershipId < b.membershipId
         AND a.isActive = 1 AND b.isActive = 1
         AND (a.endDate IS NULL OR b.startDate <= a.endDate)
         AND (b.endDate IS NULL OR a.startDate <= b.endDate)
    )
        THROW 53105, 'Active membership overlaps must be resolved before removing protection.', 1;

    DROP TRIGGER dbo.TR_StudentGroupMembership_PreventOverlap;
    DROP INDEX IX_StudentGroupMembership_OverlapCheck ON dbo.StudentGroupMembership;
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
