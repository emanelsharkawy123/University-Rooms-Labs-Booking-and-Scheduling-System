/*
  UniCalDB migration draft: prohibit an occurrence from being both the
  replacement of one occurrence and the original of another.

  Review only. Do not run until approved. Derived from the exact
  ReplacementLinks DDL in UniCalSQLFinalVersion.sql. Preserves both existing
  UNIQUE columns, the self-link CHECK, and both occurrence foreign keys.
  The trigger uses transaction-owned application locks on every affected
  occurrence ID in ascending order. UniCal writers must acquire the same
  locks before DML; this AFTER trigger is the database safety net for other
  writers. Ordering reduces logical-lock cycles but cannot prevent every
  database-lock deadlock.
*/
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;

BEGIN TRY
    BEGIN TRANSACTION;

    IF OBJECT_ID(N'dbo.ReplacementLinks', N'U') IS NULL
        THROW 52001, 'Expected dbo.ReplacementLinks was not found.', 1;
    IF COL_LENGTH(N'dbo.ReplacementLinks', N'originalOccurrenceId') IS NULL
       OR COL_LENGTH(N'dbo.ReplacementLinks', N'replacementOccurrenceId') IS NULL
       OR COL_LENGTH(N'dbo.ReplacementLinks', N'replacementLinkId') IS NULL
        THROW 52002, 'ReplacementLinks columns differ from the reviewed baseline.', 1;
    IF EXISTS (
        SELECT 1
        FROM (VALUES
            (N'replacementLinkId', TYPE_ID(N'int'), CONVERT(bit, 0)),
            (N'originalOccurrenceId', TYPE_ID(N'int'), CONVERT(bit, 0)),
            (N'replacementOccurrenceId', TYPE_ID(N'int'), CONVERT(bit, 0))
        ) expected(columnName, typeId, isNullable)
        LEFT JOIN sys.columns c
          ON c.object_id = OBJECT_ID(N'dbo.ReplacementLinks')
         AND c.name = expected.columnName
        WHERE c.column_id IS NULL OR c.user_type_id <> expected.typeId
           OR c.is_nullable <> expected.isNullable
    )
        THROW 52010, 'ReplacementLinks column types or nullability differ from the reviewed baseline.', 1;
    DECLARE @replacementCheck nvarchar(max);
    SELECT @replacementCheck = UPPER(definition)
    FROM sys.check_constraints
    WHERE parent_object_id = OBJECT_ID(N'dbo.ReplacementLinks')
      AND name = N'CK_ReplacementLinks_DifferentOccurrences'
      AND is_disabled = 0 AND is_not_trusted = 0;
    SET @replacementCheck = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(
        @replacementCheck, N'[', N''), N']', N''), N'(', N''), N')', N''), N' ', N'');
    SET @replacementCheck = REPLACE(@replacementCheck, NCHAR(9), N'');
    SET @replacementCheck = REPLACE(REPLACE(@replacementCheck, NCHAR(10), N''), NCHAR(13), N'');
    IF @replacementCheck IS NULL
       OR @replacementCheck <> N'ORIGINALOCCURRENCEID<>REPLACEMENTOCCURRENCEID'
        THROW 52011, 'ReplacementLinks self-link check definition is missing, untrusted, disabled, or incompatible.', 1;

    DECLARE @ReplacementFKs TABLE
        (fkName sysname, parentColumn sysname, referencedTable sysname, referencedColumn sysname);
    INSERT INTO @ReplacementFKs VALUES
        (N'FK_ReplacementLinks_Original', N'originalOccurrenceId', N'SessionOccurrences', N'occurrenceId'),
        (N'FK_ReplacementLinks_Replacement', N'replacementOccurrenceId', N'SessionOccurrences', N'occurrenceId');
    IF EXISTS (
        SELECT 1 FROM @ReplacementFKs e
        WHERE NOT EXISTS (
            SELECT 1
            FROM sys.foreign_keys fk
            JOIN sys.foreign_key_columns fkc ON fkc.constraint_object_id = fk.object_id
            JOIN sys.columns pc ON pc.object_id = fkc.parent_object_id AND pc.column_id = fkc.parent_column_id
            JOIN sys.tables rt ON rt.object_id = fkc.referenced_object_id
            JOIN sys.schemas rs ON rs.schema_id = rt.schema_id
            JOIN sys.columns rc ON rc.object_id = fkc.referenced_object_id AND rc.column_id = fkc.referenced_column_id
            WHERE fk.parent_object_id = OBJECT_ID(N'dbo.ReplacementLinks')
              AND fk.name = e.fkName AND fk.is_disabled = 0 AND fk.is_not_trusted = 0
              AND fk.is_not_for_replication = 0
              AND fk.delete_referential_action = 0 AND fk.update_referential_action = 0
              AND pc.name = e.parentColumn AND rt.name = e.referencedTable
              AND rs.name = N'dbo' AND rc.name = e.referencedColumn
              AND (SELECT COUNT(*) FROM sys.foreign_key_columns x
                   WHERE x.constraint_object_id = fk.object_id) = 1
        )
    )
        THROW 52013, 'A ReplacementLinks foreign key definition or state differs from baseline.', 1;
    IF NOT EXISTS (
        SELECT 1
        FROM sys.key_constraints kc
        JOIN sys.index_columns ic
          ON ic.object_id = kc.parent_object_id AND ic.index_id = kc.unique_index_id
        JOIN sys.columns c
          ON c.object_id = ic.object_id AND c.column_id = ic.column_id
        WHERE kc.parent_object_id = OBJECT_ID(N'dbo.ReplacementLinks')
          AND kc.type = N'PK' AND ic.key_ordinal = 1
          AND ic.is_descending_key = 0
          AND c.name = N'replacementLinkId'
          AND (SELECT COUNT(*) FROM sys.index_columns k
               WHERE k.object_id = kc.parent_object_id
                 AND k.index_id = kc.unique_index_id AND k.key_ordinal > 0) = 1
    )
        THROW 52012, 'ReplacementLinks primary key differs from the reviewed baseline.', 1;
    IF OBJECT_ID(N'dbo.TR_ReplacementLinks_PreventChains', N'TR') IS NOT NULL
        THROW 52003, 'The proposed replacement-chain trigger name already exists; inspect before proceeding.', 1;
    IF EXISTS (SELECT 1 FROM sys.triggers WHERE parent_id = OBJECT_ID(N'dbo.ReplacementLinks'))
        THROW 52014, 'ReplacementLinks has an existing trigger; review its enabled state and definition before proceeding.', 1;

    DECLARE @rowCount bigint;
    SELECT @rowCount = COUNT_BIG(*)
    FROM dbo.ReplacementLinks WITH (TABLOCKX, HOLDLOCK);

    IF NOT EXISTS (
        SELECT 1
        FROM sys.indexes i
        JOIN sys.index_columns ic
          ON ic.object_id = i.object_id AND ic.index_id = i.index_id
        JOIN sys.columns c
          ON c.object_id = ic.object_id AND c.column_id = ic.column_id
        WHERE i.object_id = OBJECT_ID(N'dbo.ReplacementLinks')
          AND i.is_unique = 1 AND i.is_disabled = 0 AND i.has_filter = 0
          AND ic.key_ordinal = 1 AND ic.is_descending_key = 0 AND c.name = N'originalOccurrenceId'
          AND (SELECT COUNT(*) FROM sys.index_columns k
               WHERE k.object_id = i.object_id AND k.index_id = i.index_id
                 AND k.key_ordinal > 0) = 1
    )
        THROW 52004, 'The originalOccurrenceId unique key is missing or differs from baseline.', 1;

    IF NOT EXISTS (
        SELECT 1
        FROM sys.indexes i
        JOIN sys.index_columns ic
          ON ic.object_id = i.object_id AND ic.index_id = i.index_id
        JOIN sys.columns c
          ON c.object_id = ic.object_id AND c.column_id = ic.column_id
        WHERE i.object_id = OBJECT_ID(N'dbo.ReplacementLinks')
          AND i.is_unique = 1 AND i.is_disabled = 0 AND i.has_filter = 0
          AND ic.key_ordinal = 1 AND ic.is_descending_key = 0 AND c.name = N'replacementOccurrenceId'
          AND (SELECT COUNT(*) FROM sys.index_columns k
               WHERE k.object_id = i.object_id AND k.index_id = i.index_id
                 AND k.key_ordinal > 0) = 1
    )
        THROW 52005, 'The replacementOccurrenceId unique key is missing or differs from baseline.', 1;

    IF EXISTS (
        SELECT 1
        FROM dbo.ReplacementLinks a WITH (UPDLOCK, HOLDLOCK)
        JOIN dbo.ReplacementLinks b WITH (UPDLOCK, HOLDLOCK)
          ON a.originalOccurrenceId = b.replacementOccurrenceId
         AND a.replacementLinkId <> b.replacementLinkId
    )
        THROW 52006, 'Existing replacement chains must be reviewed before adding protection.', 1;

    DECLARE @ddl nvarchar(max) = N'
CREATE TRIGGER dbo.TR_ReplacementLinks_PreventChains
ON dbo.ReplacementLinks
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;

    DECLARE @OccurrenceLocks TABLE (occurrenceId int PRIMARY KEY);
    INSERT INTO @OccurrenceLocks (occurrenceId)
        SELECT originalOccurrenceId FROM inserted
        UNION SELECT replacementOccurrenceId FROM inserted
        UNION SELECT originalOccurrenceId FROM deleted
        UNION SELECT replacementOccurrenceId FROM deleted;

    DECLARE @occurrenceId int, @resource nvarchar(255), @lockResult int;
    DECLARE lockCursor CURSOR LOCAL FAST_FORWARD FOR
        SELECT occurrenceId FROM @OccurrenceLocks ORDER BY occurrenceId;
    OPEN lockCursor;
    FETCH NEXT FROM lockCursor INTO @occurrenceId;
    WHILE @@FETCH_STATUS = 0
    BEGIN
        SET @resource = N''UniCal.ReplacementOccurrence.'' + CONVERT(nvarchar(20), @occurrenceId);
        EXEC @lockResult = sys.sp_getapplock
            @Resource = @resource,
            @LockMode = ''Exclusive'',
            @LockOwner = ''Transaction'',
            @LockTimeout = 15000,
            @DbPrincipal = ''public'';
        IF @lockResult < 0
        BEGIN
            CLOSE lockCursor;
            DEALLOCATE lockCursor;
            -- sp_getapplock return codes, including -3, do not guarantee
            -- that the caller's transaction has been rolled back.
            IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
            THROW 52007, ''Could not acquire replacement occurrence lock; retry the transaction.'', 1;
        END;
        FETCH NEXT FROM lockCursor INTO @occurrenceId;
    END;
    CLOSE lockCursor;
    DEALLOCATE lockCursor;

    IF EXISTS (
        SELECT 1
        FROM dbo.ReplacementLinks a WITH (UPDLOCK, HOLDLOCK)
        JOIN dbo.ReplacementLinks b WITH (UPDLOCK, HOLDLOCK)
          ON a.originalOccurrenceId = b.replacementOccurrenceId
         AND a.replacementLinkId <> b.replacementLinkId
        JOIN @OccurrenceLocks changedEndpoint
          ON changedEndpoint.occurrenceId = a.originalOccurrenceId
    )
    BEGIN
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW 52008, ''An occurrence cannot be both a replacement and an original replacement occurrence.'', 1;
    END;
END;';

    EXEC sys.sp_executesql @ddl;
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
