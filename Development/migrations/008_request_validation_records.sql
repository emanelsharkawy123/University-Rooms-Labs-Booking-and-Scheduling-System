/*
  UniCal migration 008 â€” Request validation history
  REVIEW ONLY â€” DO NOT EXECUTE OR DEPLOY.
  Target for static catalog review: Microsoft SQL Server 2022 (16.x).
  Catalog references are checked against the SQL Server 2022 documentation.
  This statement is not live-server compatibility verification.

  Java contract verified from RequestWorkflowRepository, RequestValidationRecord,
  ValidationStage, and ValidationResult. No separate checked-in baseline CREATE
  TABLE definition for RequestValidationRecords was found in the inspected project
  files. This migration defines the approved schema according to the current Java
  contract. The deployed schema remains unknown; live-schema review and explicit
  deployment authorization remain required.
*/
SET XACT_ABORT ON;
GO

DECLARE @migrationExecutionApproved bit = 0;
IF @migrationExecutionApproved <> 1
    THROW 58000, 'REVIEW ONLY: migration 008 is not authorized for execution or deployment.', 1;

BEGIN TRY
    BEGIN TRANSACTION;

    IF OBJECT_ID(N'dbo.RequestValidationRecords') IS NOT NULL
        THROW 58001, 'FAIL-CLOSED: dbo.RequestValidationRecords already exists as an object; inspect its exact definition before proceeding.', 1;

    IF OBJECT_ID(N'dbo.Requests', N'U') IS NULL OR OBJECT_ID(N'dbo.Users', N'U') IS NULL
        THROW 58002, 'FAIL-CLOSED: referenced dbo.Requests or dbo.Users table is absent; inspect the deployed schema.', 1;

    DECLARE @requestsId int = OBJECT_ID(N'dbo.Requests', N'U');
    DECLARE @usersId int = OBJECT_ID(N'dbo.Users', N'U');
    DECLARE @requestsKeyColumn int, @usersKeyColumn int;
    SELECT @requestsKeyColumn = column_id FROM sys.columns
     WHERE object_id = @requestsId AND name = N'requestId'
       AND system_type_id = TYPE_ID(N'int') AND user_type_id = TYPE_ID(N'int') AND is_nullable = 0;
    SELECT @usersKeyColumn = column_id FROM sys.columns
     WHERE object_id = @usersId AND name = N'userId'
       AND system_type_id = TYPE_ID(N'int') AND user_type_id = TYPE_ID(N'int') AND is_nullable = 0;
    IF @requestsKeyColumn IS NULL OR @usersKeyColumn IS NULL
        THROW 58003, 'FAIL-CLOSED: expected NOT NULL int Requests.requestId and Users.userId columns were not verified.', 1;

    IF NOT EXISTS (SELECT 1 FROM sys.indexes i
                    WHERE i.object_id = @requestsId AND i.is_unique = 1 AND i.is_disabled = 0
                      AND i.is_hypothetical = 0 AND i.has_filter = 0
                      AND (SELECT COUNT(*) FROM sys.index_columns ic
                            WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id
                              AND ic.key_ordinal > 0) = 1
                      AND EXISTS (SELECT 1 FROM sys.index_columns ic
                                   WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id
                                     AND ic.column_id = @requestsKeyColumn AND ic.key_ordinal = 1))
       OR NOT EXISTS (SELECT 1 FROM sys.indexes i
                       WHERE i.object_id = @usersId AND i.is_unique = 1 AND i.is_disabled = 0
                         AND i.is_hypothetical = 0 AND i.has_filter = 0
                         AND (SELECT COUNT(*) FROM sys.index_columns ic
                               WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id
                                 AND ic.key_ordinal > 0) = 1
                         AND EXISTS (SELECT 1 FROM sys.index_columns ic
                                      WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id
                                        AND ic.column_id = @usersKeyColumn AND ic.key_ordinal = 1))
        THROW 58004, 'FAIL-CLOSED: referenced requestId/userId columns are not verified as single-column unique keys.', 1;

    IF OBJECT_ID(N'dbo.PK_RequestValidationRecords', N'PK') IS NOT NULL
       OR OBJECT_ID(N'dbo.FK_RequestValidationRecords_Requests', N'F') IS NOT NULL
       OR OBJECT_ID(N'dbo.FK_RequestValidationRecords_ValidatedByUser', N'F') IS NOT NULL
       OR OBJECT_ID(N'dbo.CK_RequestValidationRecords_Stage', N'C') IS NOT NULL
       OR OBJECT_ID(N'dbo.CK_RequestValidationRecords_Result', N'C') IS NOT NULL
       OR EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.RequestValidationRecords'))
        THROW 58005, 'FAIL-CLOSED: one or more proposed constraint/index names already exist; inspect before proceeding.', 1;

    CREATE TABLE dbo.RequestValidationRecords
    (
        validationId int IDENTITY(1,1) NOT NULL,
        requestId int NOT NULL,
        validationStage varchar(20) COLLATE DATABASE_DEFAULT NOT NULL,
        validationResult varchar(20) COLLATE DATABASE_DEFAULT NOT NULL,
        details nvarchar(max) NULL,
        checkedAt datetime2(7) NOT NULL,
        validatedByUserId int NULL,
        CONSTRAINT PK_RequestValidationRecords PRIMARY KEY (validationId),
        CONSTRAINT FK_RequestValidationRecords_Requests FOREIGN KEY (requestId)
            REFERENCES dbo.Requests(requestId) ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT FK_RequestValidationRecords_ValidatedByUser FOREIGN KEY (validatedByUserId)
            REFERENCES dbo.Users(userId) ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT CK_RequestValidationRecords_Stage
            CHECK ((DATALENGTH(validationStage) = DATALENGTH('Initial')
                    AND validationStage COLLATE Latin1_General_100_BIN2 = 'Initial' COLLATE Latin1_General_100_BIN2)
                OR (DATALENGTH(validationStage) = DATALENGTH('Final')
                    AND validationStage COLLATE Latin1_General_100_BIN2 = 'Final' COLLATE Latin1_General_100_BIN2)),
        CONSTRAINT CK_RequestValidationRecords_Result
            CHECK ((DATALENGTH(validationResult) = DATALENGTH('Passed')
                    AND validationResult COLLATE Latin1_General_100_BIN2 = 'Passed' COLLATE Latin1_General_100_BIN2)
                OR (DATALENGTH(validationResult) = DATALENGTH('Failed')
                    AND validationResult COLLATE Latin1_General_100_BIN2 = 'Failed' COLLATE Latin1_General_100_BIN2))
    );

    CREATE INDEX IX_RequestValidationRecords_Request_CheckedAt
        ON dbo.RequestValidationRecords(requestId, checkedAt, validationId);

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
