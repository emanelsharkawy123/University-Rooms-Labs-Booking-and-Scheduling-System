/*
  UniCalDB migration 006 rollback — REVIEW-ONLY DRAFT. DO NOT EXECUTE.
  Refuses to remove selected-occurrence history or a scope value still in use.
*/
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
GO

IF DB_NAME() <> N'UniCalDB'
    THROW 56100, 'Run only against the reviewed UniCalDB target after approval.', 1;
IF @@TRANCOUNT <> 0
    THROW 56101, 'Ambient transactions are unsupported by this rollback draft.', 1;
GO

BEGIN TRY
    BEGIN TRANSACTION;

    IF OBJECT_ID(N'dbo.SessionRequests', N'U') IS NULL
        THROW 56102, 'SessionRequests is absent; inspect the target before rollback.', 1;

    IF EXISTS (SELECT 1 FROM dbo.SessionRequests WHERE changeScope=N'SelectedOccurrences')
        THROW 56103, 'Rollback refused: requests use SelectedOccurrences.', 1;

    IF OBJECT_ID(N'dbo.ResourceChangeRequestOccurrences', N'U') IS NOT NULL
    BEGIN
        IF EXISTS (SELECT 1 FROM dbo.ResourceChangeRequestOccurrences)
            THROW 56104, 'Rollback refused: selected-occurrence history exists in the child table.', 1;

        DECLARE @childObjectId int=OBJECT_ID(N'dbo.ResourceChangeRequestOccurrences',N'U');
        IF (SELECT COUNT(*) FROM sys.columns WHERE object_id=@childObjectId) <> 2
           OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=@childObjectId
                          AND name=N'requestId' AND system_type_id=TYPE_ID(N'int') AND is_nullable=0)
           OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=@childObjectId
                          AND name=N'occurrenceId' AND system_type_id=TYPE_ID(N'int') AND is_nullable=0)
            THROW 56105, 'Rollback refused: child table shape differs from the reviewed design.', 1;

        IF NOT EXISTS (
            SELECT 1 FROM sys.key_constraints kc
            JOIN sys.index_columns ic ON ic.object_id=kc.parent_object_id AND ic.index_id=kc.unique_index_id
            JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
            WHERE kc.parent_object_id=@childObjectId AND kc.type=N'PK'
              AND kc.name=N'PK_ResourceChangeRequestOccurrences'
            GROUP BY kc.name
            HAVING COUNT(*)=2
               AND MAX(CASE WHEN ic.key_ordinal=1 AND c.name=N'requestId' THEN 1 ELSE 0 END)=1
               AND MAX(CASE WHEN ic.key_ordinal=2 AND c.name=N'occurrenceId' THEN 1 ELSE 0 END)=1
        )
            THROW 56108, 'Rollback refused: child table primary key differs from the reviewed design.', 1;

        IF (SELECT COUNT(*) FROM sys.foreign_keys WHERE parent_object_id=@childObjectId) <> 2
            THROW 56112, 'Rollback refused: child table has unexpected foreign keys.', 1;

        IF NOT EXISTS (
            SELECT 1 FROM sys.foreign_keys fk
            WHERE fk.parent_object_id=@childObjectId
              AND fk.name=N'FK_ResourceChangeRequestOccurrences_ResourceChangeRequests'
              AND fk.referenced_object_id=OBJECT_ID(N'dbo.ResourceChangeRequests')
              AND fk.delete_referential_action=0 AND fk.update_referential_action=0
              AND fk.is_disabled=0 AND fk.is_not_trusted=0
        ) OR NOT EXISTS (
            SELECT 1 FROM sys.foreign_keys fk
            WHERE fk.parent_object_id=@childObjectId
              AND fk.name=N'FK_ResourceChangeRequestOccurrences_SessionOccurrences'
              AND fk.referenced_object_id=OBJECT_ID(N'dbo.SessionOccurrences')
              AND fk.delete_referential_action=0 AND fk.update_referential_action=0
              AND fk.is_disabled=0 AND fk.is_not_trusted=0
        )
            THROW 56109, 'Rollback refused: child table foreign keys differ from the reviewed design.', 1;

        IF EXISTS (
            SELECT 1 FROM sys.foreign_keys
            WHERE referenced_object_id=OBJECT_ID(N'dbo.ResourceChangeRequestOccurrences')
        )
            THROW 56106, 'Rollback refused: unexpected objects reference the child table.', 1;

        DROP TABLE dbo.ResourceChangeRequestOccurrences;
    END;

    DECLARE @scopeConstraintCount int;
    DECLARE @scopeConstraintName sysname;
    DECLARE @scopeConstraintDefinition nvarchar(max);
    SELECT @scopeConstraintCount=COUNT(*)
    FROM sys.check_constraints cc
    WHERE cc.parent_object_id=OBJECT_ID(N'dbo.SessionRequests')
      AND cc.definition LIKE N'%changeScope%';
    IF @scopeConstraintCount <> 1
        THROW 56107, 'Rollback refused: expected exactly one changeScope check.', 1;

    SELECT @scopeConstraintName=cc.name, @scopeConstraintDefinition=cc.definition
    FROM sys.check_constraints cc
    WHERE cc.parent_object_id=OBJECT_ID(N'dbo.SessionRequests')
      AND cc.definition LIKE N'%changeScope%';

    IF @scopeConstraintDefinition NOT LIKE N'%OneOccurrence%'
       OR @scopeConstraintDefinition NOT LIKE N'%RemainingOccurrencesFromDate%'
       OR EXISTS (SELECT 1 FROM sys.check_constraints cc
                  WHERE cc.parent_object_id=OBJECT_ID(N'dbo.SessionRequests')
                    AND cc.name=@scopeConstraintName
                    AND (cc.is_disabled=1 OR cc.is_not_trusted=1))
        THROW 56110, 'Rollback refused: changeScope check differs from the reviewed baseline.', 1;

    DECLARE @scopeDefinitionWithoutValues nvarchar(max) =
        REPLACE(REPLACE(REPLACE(@scopeConstraintDefinition,
            N'''OneOccurrence''', N''),
            N'''RemainingOccurrencesFromDate''', N''),
            N'''SelectedOccurrences''', N'');
    IF CHARINDEX(N'''', @scopeDefinitionWithoutValues) > 0
        THROW 56111, 'Rollback refused: changeScope check contains an unexpected string value.', 1;

    IF @scopeConstraintDefinition LIKE N'%SelectedOccurrences%'
    BEGIN
        DECLARE @dropScopeConstraint nvarchar(max)=
            N'ALTER TABLE dbo.SessionRequests DROP CONSTRAINT ' + QUOTENAME(@scopeConstraintName) + N';';
        EXEC sys.sp_executesql @dropScopeConstraint;

        ALTER TABLE dbo.SessionRequests WITH CHECK
        ADD CONSTRAINT CK_SessionRequests_ChangeScope
        CHECK (changeScope IS NULL OR changeScope IN
            (N'OneOccurrence', N'RemainingOccurrencesFromDate'));
    END;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
