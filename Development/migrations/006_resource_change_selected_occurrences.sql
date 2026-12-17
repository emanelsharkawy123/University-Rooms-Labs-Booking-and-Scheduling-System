/*
  UniCalDB migration 006 — Resource Change selected occurrences
  REVIEW-ONLY DRAFT. DO NOT EXECUTE OR DEPLOY.

  Based on the checked-in UniCalSQLFinalVersion.sql only. Read-only metadata
  inspection of the configured local database was unavailable. Before use,
  verify the live definitions, indexes, foreign keys, permissions, triggers,
  and existing request data. This script fails closed on unexpected objects.
*/
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
GO

IF DB_NAME() <> N'UniCalDB'
    THROW 56000, 'Run only against the reviewed UniCalDB target after approval.', 1;
IF @@TRANCOUNT <> 0
    THROW 56001, 'Ambient transactions are unsupported by this migration draft.', 1;
GO

BEGIN TRY
    BEGIN TRANSACTION;

    IF OBJECT_ID(N'dbo.SessionRequests', N'U') IS NULL
       OR OBJECT_ID(N'dbo.ResourceChangeRequests', N'U') IS NULL
       OR OBJECT_ID(N'dbo.SessionOccurrences', N'U') IS NULL
        THROW 56002, 'Expected checked-in request and occurrence tables are absent.', 1;

    IF COL_LENGTH(N'dbo.SessionRequests', N'requestId') IS NULL
       OR COL_LENGTH(N'dbo.SessionRequests', N'sessionId') IS NULL
       OR COL_LENGTH(N'dbo.SessionRequests', N'occurrenceId') IS NULL
       OR COL_LENGTH(N'dbo.SessionRequests', N'requestType') IS NULL
       OR COL_LENGTH(N'dbo.SessionRequests', N'changeScope') IS NULL
       OR COL_LENGTH(N'dbo.SessionRequests', N'effectiveFromDate') IS NULL
        THROW 56003, 'SessionRequests columns differ from the reviewed baseline.', 1;

    IF COL_LENGTH(N'dbo.ResourceChangeRequests', N'requestId') IS NULL
       OR COL_LENGTH(N'dbo.SessionOccurrences', N'occurrenceId') IS NULL
        THROW 56004, 'Required request or occurrence key columns are absent.', 1;

    IF EXISTS (
        SELECT 1 FROM dbo.SessionRequests
        WHERE changeScope IS NOT NULL
          AND changeScope NOT IN (N'OneOccurrence', N'RemainingOccurrencesFromDate', N'SelectedOccurrences')
    )
        THROW 56005, 'Existing changeScope data includes an unsupported value; review data before migration.', 1;

    DECLARE @scopeConstraintCount int;
    DECLARE @scopeConstraintName sysname;
    DECLARE @scopeConstraintDefinition nvarchar(max);
    SELECT @scopeConstraintCount = COUNT(*)
    FROM sys.check_constraints cc
    WHERE cc.parent_object_id = OBJECT_ID(N'dbo.SessionRequests')
      AND cc.definition LIKE N'%changeScope%';

    IF @scopeConstraintCount <> 1
        THROW 56006, 'Expected exactly one SessionRequests changeScope check; inspect live constraints.', 1;

    SELECT @scopeConstraintName = cc.name, @scopeConstraintDefinition = cc.definition
    FROM sys.check_constraints cc
    WHERE cc.parent_object_id = OBJECT_ID(N'dbo.SessionRequests')
      AND cc.definition LIKE N'%changeScope%';

    IF @scopeConstraintDefinition NOT LIKE N'%OneOccurrence%'
       OR @scopeConstraintDefinition NOT LIKE N'%RemainingOccurrencesFromDate%'
       OR EXISTS (SELECT 1 FROM sys.check_constraints cc
                  WHERE cc.parent_object_id=OBJECT_ID(N'dbo.SessionRequests')
                    AND cc.name=@scopeConstraintName
                    AND (cc.is_disabled=1 OR cc.is_not_trusted=1))
        THROW 56007, 'The existing changeScope check does not match the reviewed baseline.', 1;

    IF @scopeConstraintDefinition NOT LIKE N'%SelectedOccurrences%'
    BEGIN
        DECLARE @dropScopeConstraint nvarchar(max) =
            N'ALTER TABLE dbo.SessionRequests DROP CONSTRAINT ' + QUOTENAME(@scopeConstraintName) + N';';
        EXEC sys.sp_executesql @dropScopeConstraint;

        ALTER TABLE dbo.SessionRequests WITH CHECK
        ADD CONSTRAINT CK_SessionRequests_ChangeScope
        CHECK (changeScope IS NULL OR changeScope IN
            (N'OneOccurrence', N'RemainingOccurrencesFromDate', N'SelectedOccurrences'));
    END;
    ELSE IF @scopeConstraintName <> N'CK_SessionRequests_ChangeScope'
        THROW 56011, 'A SelectedOccurrences check exists under an unexpected name; inspect before proceeding.', 1;

    DECLARE @scopeDefinitionWithoutValues nvarchar(max) =
        REPLACE(REPLACE(REPLACE(@scopeConstraintDefinition,
            N'''OneOccurrence''', N''),
            N'''RemainingOccurrencesFromDate''', N''),
            N'''SelectedOccurrences''', N'');
    IF CHARINDEX(N'''', @scopeDefinitionWithoutValues) > 0
        THROW 56012, 'The existing scope check contains an unexpected string value.', 1;

    IF OBJECT_ID(N'dbo.ResourceChangeRequestOccurrences', N'U') IS NULL
    BEGIN
        CREATE TABLE dbo.ResourceChangeRequestOccurrences (
            requestId INT NOT NULL,
            occurrenceId INT NOT NULL,
            CONSTRAINT PK_ResourceChangeRequestOccurrences
                PRIMARY KEY (requestId, occurrenceId),
            CONSTRAINT FK_ResourceChangeRequestOccurrences_ResourceChangeRequests
                FOREIGN KEY (requestId)
                REFERENCES dbo.ResourceChangeRequests(requestId),
            CONSTRAINT FK_ResourceChangeRequestOccurrences_SessionOccurrences
                FOREIGN KEY (occurrenceId)
                REFERENCES dbo.SessionOccurrences(occurrenceId)
        );
    END
    ELSE
    BEGIN
        DECLARE @selectedObjectId int = OBJECT_ID(N'dbo.ResourceChangeRequestOccurrences', N'U');
        IF (SELECT COUNT(*) FROM sys.columns WHERE object_id=@selectedObjectId) <> 2
           OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=@selectedObjectId
                          AND name=N'requestId' AND system_type_id=TYPE_ID(N'int') AND is_nullable=0)
           OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=@selectedObjectId
                          AND name=N'occurrenceId' AND system_type_id=TYPE_ID(N'int') AND is_nullable=0)
            THROW 56008, 'Existing selected-occurrence table has incompatible columns.', 1;

        IF NOT EXISTS (
            SELECT 1 FROM sys.key_constraints kc
            JOIN sys.index_columns ic ON ic.object_id=kc.parent_object_id AND ic.index_id=kc.unique_index_id
            JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
            WHERE kc.parent_object_id=@selectedObjectId AND kc.type=N'PK'
              AND kc.name=N'PK_ResourceChangeRequestOccurrences'
            GROUP BY kc.name
            HAVING COUNT(*)=2
               AND MAX(CASE WHEN ic.key_ordinal=1 AND c.name=N'requestId' THEN 1 ELSE 0 END)=1
               AND MAX(CASE WHEN ic.key_ordinal=2 AND c.name=N'occurrenceId' THEN 1 ELSE 0 END)=1
        )
            THROW 56009, 'Existing selected-occurrence table lacks the expected composite primary key.', 1;

        IF (SELECT COUNT(*) FROM sys.foreign_keys WHERE parent_object_id=@selectedObjectId) <> 2
            THROW 56013, 'Existing selected-occurrence table has unexpected foreign keys.', 1;

        IF NOT EXISTS (
            SELECT 1 FROM sys.foreign_keys fk
            WHERE fk.parent_object_id=@selectedObjectId
              AND fk.name=N'FK_ResourceChangeRequestOccurrences_ResourceChangeRequests'
              AND fk.referenced_object_id=OBJECT_ID(N'dbo.ResourceChangeRequests')
              AND fk.delete_referential_action=0 AND fk.update_referential_action=0
              AND fk.is_disabled=0 AND fk.is_not_trusted=0
              AND (SELECT COUNT(*) FROM sys.foreign_key_columns fkc
                   WHERE fkc.constraint_object_id=fk.object_id)=1
              AND EXISTS (SELECT 1 FROM sys.foreign_key_columns fkc
                          JOIN sys.columns pc ON pc.object_id=fkc.parent_object_id
                                              AND pc.column_id=fkc.parent_column_id
                          JOIN sys.columns rc ON rc.object_id=fkc.referenced_object_id
                                              AND rc.column_id=fkc.referenced_column_id
                          WHERE fkc.constraint_object_id=fk.object_id
                            AND pc.name=N'requestId' AND rc.name=N'requestId')
        ) OR NOT EXISTS (
            SELECT 1 FROM sys.foreign_keys fk
            WHERE fk.parent_object_id=@selectedObjectId
              AND fk.name=N'FK_ResourceChangeRequestOccurrences_SessionOccurrences'
              AND fk.referenced_object_id=OBJECT_ID(N'dbo.SessionOccurrences')
              AND fk.delete_referential_action=0 AND fk.update_referential_action=0
              AND fk.is_disabled=0 AND fk.is_not_trusted=0
              AND (SELECT COUNT(*) FROM sys.foreign_key_columns fkc
                   WHERE fkc.constraint_object_id=fk.object_id)=1
              AND EXISTS (SELECT 1 FROM sys.foreign_key_columns fkc
                          JOIN sys.columns pc ON pc.object_id=fkc.parent_object_id
                                              AND pc.column_id=fkc.parent_column_id
                          JOIN sys.columns rc ON rc.object_id=fkc.referenced_object_id
                                              AND rc.column_id=fkc.referenced_column_id
                          WHERE fkc.constraint_object_id=fk.object_id
                            AND pc.name=N'occurrenceId' AND rc.name=N'occurrenceId')
        )
            THROW 56010, 'Existing selected-occurrence table lacks the expected foreign keys.', 1;
    END;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
