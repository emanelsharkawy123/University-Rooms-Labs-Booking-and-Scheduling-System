/*
  Rollback draft for 002_prevent_replacement_chains.sql.
  Review only. Before running, stop replacement creation and verify no
  replacement chains exist. Dropping this trigger removes database-level
  protection of an approved rule; prefer a corrected forward migration.
*/
SET XACT_ABORT ON;
BEGIN TRY
    BEGIN TRANSACTION;

    IF OBJECT_ID(N'dbo.TR_ReplacementLinks_PreventChains', N'TR') IS NULL
        THROW 52101, 'The proposed replacement-chain trigger was not found.', 1;
    DECLARE @installedDefinition nvarchar(max);
    DECLARE @expectedInstalledTriggerHash varbinary(32) = NULL;
    SELECT @installedDefinition = definition
    FROM sys.sql_modules
    WHERE object_id = OBJECT_ID(N'dbo.TR_ReplacementLinks_PreventChains', N'TR');
    IF @installedDefinition IS NULL OR @expectedInstalledTriggerHash IS NULL
        THROW 52103, 'Capture and review the installed trigger definition before rollback.', 1;
    IF HASHBYTES('SHA2_256', CONVERT(varbinary(max), @installedDefinition)) <> @expectedInstalledTriggerHash
        THROW 52104, 'Installed trigger hash differs from the reviewed migration; rollback stopped.', 1;
    IF EXISTS (SELECT 1 FROM sys.triggers
               WHERE object_id = OBJECT_ID(N'dbo.TR_ReplacementLinks_PreventChains', N'TR')
                 AND (is_disabled = 1 OR is_instead_of_trigger = 1))
        THROW 52105, 'Installed trigger state differs from the reviewed migration; rollback stopped.', 1;
    IF NOT EXISTS (SELECT 1 FROM sys.triggers
                   WHERE object_id = OBJECT_ID(N'dbo.TR_ReplacementLinks_PreventChains', N'TR')
                     AND is_disabled = 0 AND is_instead_of_trigger = 0)
       OR (SELECT COUNT(*) FROM sys.trigger_events
           WHERE object_id = OBJECT_ID(N'dbo.TR_ReplacementLinks_PreventChains', N'TR')) <> 2
       OR NOT EXISTS (SELECT 1 FROM sys.trigger_events
                      WHERE object_id = OBJECT_ID(N'dbo.TR_ReplacementLinks_PreventChains', N'TR')
                        AND type_desc = N'INSERT')
       OR NOT EXISTS (SELECT 1 FROM sys.trigger_events
                      WHERE object_id = OBJECT_ID(N'dbo.TR_ReplacementLinks_PreventChains', N'TR')
                        AND type_desc = N'UPDATE')
        THROW 52106, 'Installed trigger must be enabled, AFTER, and have exactly INSERT and UPDATE events; rollback stopped.', 1;

    DECLARE @rowCount bigint;
    SELECT @rowCount = COUNT_BIG(*)
    FROM dbo.ReplacementLinks WITH (TABLOCKX, HOLDLOCK);

    IF EXISTS (
        SELECT 1
        FROM dbo.ReplacementLinks a WITH (UPDLOCK, HOLDLOCK)
        JOIN dbo.ReplacementLinks b WITH (UPDLOCK, HOLDLOCK)
          ON a.originalOccurrenceId = b.replacementOccurrenceId
         AND a.replacementLinkId <> b.replacementLinkId
    )
        THROW 52102, 'Existing replacement chains must be resolved before rollback.', 1;

    DROP TRIGGER dbo.TR_ReplacementLinks_PreventChains;
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
