/*
  Emergency recovery template for Migration 001. Review only; do not run.

  There is intentionally no assumed rollback body here. Before any recovery,
  disable instructor-reassignment writes in the application, capture and
  verify the pre-migration live trigger, and prepare a reviewed CREATE OR ALTER
  batch from that captured definition. Restoring an older restrictive trigger
  temporarily blocks an approved workflow and does not undo any reassignment
  data. Prefer a corrected forward migration whenever possible.
*/
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;

DECLARE @targetObjectId int = OBJECT_ID(N'dbo.TR_OccurrenceInstructorAssignments_Validate', N'TR');
DECLARE @currentDefinition nvarchar(max);
-- Populate from the separately reviewed post-migration live definition.
DECLARE @expectedCurrentDefinitionHash varbinary(32) = NULL;
-- Record the SHA-256 from the secure pre-migration definition capture.
DECLARE @verifiedPreMigrationDefinitionHash varbinary(32) = NULL;
-- Paste the captured OBJECT_DEFINITION output used to calculate that hash.
DECLARE @capturedPreMigrationDefinition nvarchar(max) = NULL;
DECLARE @verifiedRestoreUsesAnsiNulls bit = NULL;
DECLARE @verifiedRestoreUsesQuotedIdentifier bit = NULL;
-- Paste a reviewed CREATE OR ALTER TRIGGER batch derived from the captured,
-- verified pre-migration live definition. Do not copy it from the creation
-- script unless its hash was confirmed to match the live pre-migration body.
DECLARE @verifiedRestoreBatch nvarchar(max) = NULL;

SELECT @currentDefinition = definition
FROM sys.sql_modules
WHERE object_id = @targetObjectId;

IF @targetObjectId IS NULL OR @currentDefinition IS NULL
    THROW 51101, 'Expected trigger was not found or its definition is not visible.', 1;
IF @expectedCurrentDefinitionHash IS NULL OR @verifiedRestoreBatch IS NULL
   OR @verifiedPreMigrationDefinitionHash IS NULL
   OR @capturedPreMigrationDefinition IS NULL
   OR @verifiedRestoreUsesAnsiNulls IS NULL
   OR @verifiedRestoreUsesQuotedIdentifier IS NULL
    THROW 51102, 'Recovery is gated: supply the verified pre/post hashes, captured restore batch, and captured module SET options.', 1;
IF @verifiedRestoreUsesAnsiNulls <> 1 OR @verifiedRestoreUsesQuotedIdentifier <> 1
    THROW 51105, 'This template preserves only ON module SET options; prepare a reviewed variant for other captured settings.', 1;
IF HASHBYTES('SHA2_256', CONVERT(varbinary(max), @currentDefinition)) <> @expectedCurrentDefinitionHash
    THROW 51103, 'Current trigger differs from the reviewed migration; recovery stopped.', 1;
IF HASHBYTES('SHA2_256', CONVERT(varbinary(max), @capturedPreMigrationDefinition)) <> @verifiedPreMigrationDefinitionHash
    THROW 51106, 'Captured pre-migration definition does not match its verified hash; recovery stopped.', 1;
IF CHARINDEX(N'CREATE OR ALTER TRIGGER', UPPER(@verifiedRestoreBatch)) = 0
    THROW 51104, 'Restore batch must be a reviewed CREATE OR ALTER TRIGGER statement.', 1;

BEGIN TRY
    BEGIN TRANSACTION;
    EXEC sys.sp_executesql @verifiedRestoreBatch;
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
