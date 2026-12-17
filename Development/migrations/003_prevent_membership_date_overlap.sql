/*
  UniCalDB migration 003 — REVIEW-ONLY DRAFT. DO NOT EXECUTE.

  Corrects the old lock order: controlled procedures take the student/semester
  application lock before any membership-history read or DML. The AFTER trigger
  is a set-based integrity backstop and MUST NOT acquire an application lock.

  Fail-closed gates (expected deployed hashes, target application principal,
  schema ownership, and effective grants) are deliberately unresolved. This
  script is not deployable until a separately authorized live inventory and
  permission review fill those gates. Existing data is never rewritten.
*/
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
GO

/* ---------- Fail-closed preflight ---------- */
DECLARE @expectedRoleTriggerHash varbinary(32) = NULL; -- REQUIRED live reviewed SHA2_256
DECLARE @targetApplicationUser sysname = NULL;         -- REQUIRED exact DB principal; name alone proves no permissions
DECLARE @roleTriggerDefinition nvarchar(max);
DECLARE @roleTriggerId int = OBJECT_ID(N'dbo.TR_StudentGroupMembership_ValidateRole', N'TR');

IF @expectedRoleTriggerHash IS NULL
    THROW 53011, 'FAIL-CLOSED: review deployed role-trigger definition and set its expected hash.', 1;
IF @targetApplicationUser IS NULL
    THROW 53016, 'FAIL-CLOSED: identify the application principal; a name alone does not establish safe permissions.', 1;
IF OBJECT_ID(N'dbo.StudentGroupMembership', N'U') IS NULL
   OR OBJECT_ID(N'dbo.Users', N'U') IS NULL
   OR OBJECT_ID(N'dbo.StudentGroups', N'U') IS NULL
   OR OBJECT_ID(N'dbo.Semesters', N'U') IS NULL
   OR OBJECT_ID(N'dbo.AuditLogs', N'U') IS NULL
    THROW 53001, 'Expected reviewed membership, parent, and AuditLogs tables were not found.', 1;
IF COL_LENGTH(N'dbo.AuditLogs',N'userId') IS NULL
 OR COL_LENGTH(N'dbo.AuditLogs',N'action') IS NULL
 OR COL_LENGTH(N'dbo.AuditLogs',N'entityType') IS NULL
 OR COL_LENGTH(N'dbo.AuditLogs',N'entityId') IS NULL
 OR COL_LENGTH(N'dbo.AuditLogs',N'previousValues') IS NULL
 OR COL_LENGTH(N'dbo.AuditLogs',N'newValues') IS NULL
 OR COL_LENGTH(N'dbo.AuditLogs',N'performedAt') IS NULL
    THROW 53017, 'AuditLogs does not expose the reviewed actor/action/entity/JSON/UTC timestamp contract.', 1;
IF EXISTS (SELECT 1 FROM sys.columns c WHERE c.object_id=OBJECT_ID(N'dbo.AuditLogs')
 AND ((c.name=N'userId' AND (c.user_type_id<>TYPE_ID(N'int') OR c.is_nullable<>0))
   OR (c.name=N'action' AND (c.user_type_id<>TYPE_ID(N'nvarchar') OR c.max_length<>200 OR c.is_nullable<>0))
   OR (c.name=N'entityType' AND (c.user_type_id<>TYPE_ID(N'nvarchar') OR c.max_length<>200 OR c.is_nullable<>0))
   OR (c.name=N'entityId' AND (c.user_type_id<>TYPE_ID(N'int') OR c.is_nullable<>1))
   OR (c.name IN(N'previousValues',N'newValues') AND (c.user_type_id<>TYPE_ID(N'nvarchar') OR c.max_length<>-1 OR c.is_nullable<>1))
   OR (c.name=N'performedAt' AND (c.user_type_id<>TYPE_ID(N'datetime2') OR c.is_nullable<>0))))
    THROW 53017, 'AuditLogs column types, lengths, or nullability differ from the source contract.', 1;
IF NOT EXISTS (SELECT 1 FROM sys.foreign_keys fk
               JOIN sys.foreign_key_columns fkc ON fkc.constraint_object_id=fk.object_id
               JOIN sys.columns pc ON pc.object_id=fkc.parent_object_id AND pc.column_id=fkc.parent_column_id
               JOIN sys.tables rt ON rt.object_id=fkc.referenced_object_id
               JOIN sys.schemas rs ON rs.schema_id=rt.schema_id
               JOIN sys.columns rc ON rc.object_id=fkc.referenced_object_id AND rc.column_id=fkc.referenced_column_id
               WHERE fk.parent_object_id=OBJECT_ID(N'dbo.AuditLogs') AND fk.name=N'FK_AuditLogs_Users'
                 AND fk.is_disabled=0 AND fk.is_not_trusted=0 AND fk.is_not_for_replication=0
                 AND fk.delete_referential_action=0 AND fk.update_referential_action=0 AND pc.name=N'userId'
                 AND rs.name=N'dbo' AND rt.name=N'Users' AND rc.name=N'userId'
                 AND (SELECT COUNT(*) FROM sys.foreign_key_columns x WHERE x.constraint_object_id=fk.object_id)=1)
 OR (SELECT COUNT(*) FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AuditLogs'))<>1
    THROW 53017, 'AuditLogs actor foreign key differs from the source contract.', 1;
IF NOT EXISTS (SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AuditLogs')
               AND name=N'CK_AuditLogs_PreviousJSON' AND is_disabled=0 AND is_not_trusted=0)
 OR NOT EXISTS (SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AuditLogs')
               AND name=N'CK_AuditLogs_NewJSON' AND is_disabled=0 AND is_not_trusted=0)
    THROW 53017, 'AuditLogs JSON constraints are absent, disabled, or untrusted.', 1;
DECLARE @auditPreviousCheck nvarchar(max),@auditNewCheck nvarchar(max);
SELECT @auditPreviousCheck=UPPER(definition) FROM sys.check_constraints
 WHERE parent_object_id=OBJECT_ID(N'dbo.AuditLogs') AND name=N'CK_AuditLogs_PreviousJSON';
SELECT @auditNewCheck=UPPER(definition) FROM sys.check_constraints
 WHERE parent_object_id=OBJECT_ID(N'dbo.AuditLogs') AND name=N'CK_AuditLogs_NewJSON';
SET @auditPreviousCheck=REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(@auditPreviousCheck,N'[',N''),N']',N''),N'(',N''),N')',N''),N' ',N'');
SET @auditNewCheck=REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(@auditNewCheck,N'[',N''),N']',N''),N'(',N''),N')',N''),N' ',N'');
SET @auditPreviousCheck=REPLACE(REPLACE(REPLACE(@auditPreviousCheck,NCHAR(9),N''),NCHAR(10),N''),NCHAR(13),N'');
SET @auditNewCheck=REPLACE(REPLACE(REPLACE(@auditNewCheck,NCHAR(9),N''),NCHAR(10),N''),NCHAR(13),N'');
IF @auditPreviousCheck<>N'PREVIOUSVALUESISNULLORISJSONPREVIOUSVALUES=1'
 OR @auditNewCheck<>N'NEWVALUESISNULLORISJSONNEWVALUES=1'
    THROW 53017, 'AuditLogs JSON check logic differs from the reviewed source contract.', 1;
IF OBJECT_ID(N'dbo.usp_StudentGroupMembership_Assign', N'P') IS NOT NULL
   OR OBJECT_ID(N'dbo.usp_StudentGroupMembership_Transfer', N'P') IS NOT NULL
   OR OBJECT_ID(N'dbo.TR_StudentGroupMembership_PreventOverlap', N'TR') IS NOT NULL
   OR EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.StudentGroupMembership')
              AND name = N'IX_StudentGroupMembership_OverlapCheck')
    THROW 53003, 'One or more migration objects already exist; inventory state before proceeding.', 1;

IF COL_LENGTH(N'dbo.StudentGroupMembership', N'membershipId') IS NULL
 OR COL_LENGTH(N'dbo.StudentGroupMembership', N'studentId') IS NULL
 OR COL_LENGTH(N'dbo.StudentGroupMembership', N'groupId') IS NULL
 OR COL_LENGTH(N'dbo.StudentGroupMembership', N'semesterId') IS NULL
 OR COL_LENGTH(N'dbo.StudentGroupMembership', N'startDate') IS NULL
 OR COL_LENGTH(N'dbo.StudentGroupMembership', N'endDate') IS NULL
 OR COL_LENGTH(N'dbo.StudentGroupMembership', N'isActive') IS NULL
    THROW 53002, 'Membership columns differ from the reviewed schema.', 1;
IF EXISTS (
    SELECT 1 FROM sys.columns c WHERE c.object_id = OBJECT_ID(N'dbo.StudentGroupMembership')
      AND ((c.name IN (N'membershipId',N'studentId',N'groupId',N'semesterId')
            AND (c.user_type_id <> TYPE_ID(N'int') OR c.is_nullable <> 0))
        OR (c.name = N'startDate' AND (c.user_type_id <> TYPE_ID(N'date') OR c.is_nullable <> 0))
        OR (c.name = N'endDate' AND (c.user_type_id <> TYPE_ID(N'date') OR c.is_nullable <> 1))
        OR (c.name = N'isActive' AND (c.user_type_id <> TYPE_ID(N'bit') OR c.is_nullable <> 0)))
)
    THROW 53008, 'Membership column types/nullability differ from the reviewed schema.', 1;

DECLARE @dateCheck nvarchar(max);
SELECT @dateCheck = UPPER(definition) FROM sys.check_constraints
 WHERE parent_object_id = OBJECT_ID(N'dbo.StudentGroupMembership')
   AND name = N'CK_Membership_Dates' AND is_disabled = 0 AND is_not_trusted = 0;
SET @dateCheck = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(@dateCheck,N'[',N''),N']',N''),N'(',N''),N')',N''),N' ',N'');
SET @dateCheck = REPLACE(REPLACE(REPLACE(@dateCheck,NCHAR(9),N''),NCHAR(10),N''),NCHAR(13),N'');
IF @dateCheck IS NULL OR @dateCheck <> N'ENDDATEISNULLORENDDATE>=STARTDATE'
    THROW 53009, 'Membership date check is absent, untrusted, disabled, or incompatible.', 1;

DECLARE @ExpectedMembershipFK TABLE(fkName sysname,parentColumn sysname,referencedTable sysname,referencedColumn sysname);
INSERT INTO @ExpectedMembershipFK VALUES
 (N'FK_Membership_Users',N'studentId',N'Users',N'userId'),
 (N'FK_Membership_Groups',N'groupId',N'StudentGroups',N'groupId'),
 (N'FK_Membership_Semesters',N'semesterId',N'Semesters',N'semesterId');
IF EXISTS(SELECT 1 FROM @ExpectedMembershipFK e WHERE NOT EXISTS(
 SELECT 1 FROM sys.foreign_keys fk
 JOIN sys.foreign_key_columns fkc ON fkc.constraint_object_id=fk.object_id
 JOIN sys.columns pc ON pc.object_id=fkc.parent_object_id AND pc.column_id=fkc.parent_column_id
 JOIN sys.tables rt ON rt.object_id=fkc.referenced_object_id
 JOIN sys.schemas rs ON rs.schema_id=rt.schema_id
 JOIN sys.columns rc ON rc.object_id=fkc.referenced_object_id AND rc.column_id=fkc.referenced_column_id
 WHERE fk.parent_object_id=OBJECT_ID(N'dbo.StudentGroupMembership') AND fk.name=e.fkName
   AND fk.is_disabled=0 AND fk.is_not_trusted=0 AND fk.is_not_for_replication=0
   AND fk.delete_referential_action=0 AND fk.update_referential_action=0
   AND pc.name=e.parentColumn AND rs.name=N'dbo' AND rt.name=e.referencedTable AND rc.name=e.referencedColumn
   AND (SELECT COUNT(*) FROM sys.foreign_key_columns x WHERE x.constraint_object_id=fk.object_id)=1))
 OR (SELECT COUNT(*) FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.StudentGroupMembership'))<>3
    THROW 53015, 'Membership FK definitions differ from the reviewed source contract.', 1;
IF NOT EXISTS (SELECT 1 FROM sys.key_constraints kc JOIN sys.index_columns ic
               ON ic.object_id=kc.parent_object_id AND ic.index_id=kc.unique_index_id
               JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
               WHERE kc.parent_object_id=OBJECT_ID(N'dbo.StudentGroupMembership') AND kc.type=N'PK'
                 AND c.name=N'membershipId' AND ic.key_ordinal=1)
    THROW 53010, 'Membership primary key differs from the reviewed schema.', 1;

SELECT @roleTriggerDefinition = sm.definition FROM sys.sql_modules sm WHERE sm.object_id=@roleTriggerId;
IF @roleTriggerId IS NULL OR @roleTriggerDefinition IS NULL
    THROW 53011, 'Membership role-validation trigger is missing or not visible.', 1;
IF HASHBYTES('SHA2_256', CONVERT(varbinary(max),@roleTriggerDefinition)) <> @expectedRoleTriggerHash
    THROW 53012, 'Membership role-validation trigger hash differs from reviewed live baseline.', 1;
IF NOT EXISTS (SELECT 1 FROM sys.triggers WHERE object_id=@roleTriggerId
               AND is_disabled=0 AND is_instead_of_trigger=0)
 OR (SELECT COUNT(*) FROM sys.trigger_events WHERE object_id=@roleTriggerId) <> 2
 OR NOT EXISTS (SELECT 1 FROM sys.trigger_events WHERE object_id=@roleTriggerId AND type_desc=N'INSERT')
 OR NOT EXISTS (SELECT 1 FROM sys.trigger_events WHERE object_id=@roleTriggerId AND type_desc=N'UPDATE')
    THROW 53013, 'Membership role-validation trigger state/events differ from baseline.', 1;
IF EXISTS (SELECT 1 FROM sys.triggers WHERE parent_id=OBJECT_ID(N'dbo.StudentGroupMembership')
           AND object_id<>@roleTriggerId)
    THROW 53014, 'Unexpected membership trigger exists; inspect it rather than replacing it.', 1;

/* The target account's complete effective permissions and role membership
   must be reviewed through authorized live inventory and permission testing.
   A non-NULL @targetApplicationUser only identifies a name: it does NOT prove
   recursive role memberships, effective direct/inherited grants, absence of
   db_owner/sysadmin or other write bypasses, actual same-owner dbo ownership
   chaining, or safe procedure execution under that principal. Verify object
   and schema ownership and explicitly test access using the real application
   role/principal. Keep the final permission gate below; do not replace this
   note with guessed GRANT, DENY, role membership, or EXECUTE AS statements. */

BEGIN TRY
    BEGIN TRANSACTION;

    /* Serialize this inventory/install against membership DML. This is a
       deployment table lock, not the runtime per-key lock. */
    DECLARE @inventoryCount bigint;
    SELECT @inventoryCount=COUNT_BIG(*) FROM dbo.StudentGroupMembership WITH (TABLOCKX,HOLDLOCK);
    IF EXISTS (
        SELECT 1 FROM dbo.StudentGroupMembership a WITH (UPDLOCK,HOLDLOCK)
        JOIN dbo.StudentGroupMembership b WITH (UPDLOCK,HOLDLOCK)
          ON a.studentId=b.studentId AND a.semesterId=b.semesterId
         AND a.membershipId<b.membershipId AND a.isActive=1 AND b.isActive=1
         AND (a.endDate IS NULL OR b.startDate<=a.endDate)
         AND (b.endDate IS NULL OR a.startDate<=b.endDate))
        THROW 53005, 'Existing active membership overlaps require explicit reconciliation.', 1;

    CREATE INDEX IX_StudentGroupMembership_OverlapCheck
        ON dbo.StudentGroupMembership(studentId,semesterId,isActive,startDate)
        INCLUDE(endDate);

    EXEC(N'
CREATE TRIGGER dbo.TR_StudentGroupMembership_PreventOverlap
ON dbo.StudentGroupMembership
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    DECLARE @Keys TABLE(studentId int NOT NULL, semesterId int NOT NULL,
                        PRIMARY KEY(studentId,semesterId));
    INSERT INTO @Keys(studentId,semesterId)
      SELECT studentId,semesterId FROM inserted
      UNION SELECT studentId,semesterId FROM deleted;

    /* No sp_getapplock here: procedures acquire the application lock before
       DML. This trigger validates the resulting set only. */
    IF EXISTS (
      SELECT 1
      FROM dbo.StudentGroupMembership a WITH (UPDLOCK,HOLDLOCK,INDEX(IX_StudentGroupMembership_OverlapCheck))
      JOIN dbo.StudentGroupMembership b WITH (UPDLOCK,HOLDLOCK,INDEX(IX_StudentGroupMembership_OverlapCheck))
        ON a.studentId=b.studentId AND a.semesterId=b.semesterId
       AND a.membershipId<b.membershipId AND a.isActive=1 AND b.isActive=1
       AND (a.endDate IS NULL OR b.startDate<=a.endDate)
       AND (b.endDate IS NULL OR a.startDate<=b.endDate)
      JOIN @Keys k ON k.studentId=a.studentId AND k.semesterId=a.semesterId)
    BEGIN
      IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
      THROW 53007, ''Active membership periods overlap inclusively for this student and semester.'', 1;
    END;
END;');

    /* Create procedures using dynamic batches so this draft retains one
       migration transaction. Each procedure rejects ambient transactions,
       owns the transaction, and takes the lock before reading membership. */
    EXEC(N'
CREATE PROCEDURE dbo.usp_StudentGroupMembership_Assign
    @StudentId int, @GroupId int, @SemesterId int,
    @StartDate date, @AdminActorId int, @EndDate date = NULL,
    @MembershipId int OUTPUT
AS
BEGIN
    SET NOCOUNT ON; SET XACT_ABORT ON;
    IF @@TRANCOUNT<>0 THROW 53020, ''Ambient transactions are unsupported.'', 1;
    IF @StudentId IS NULL OR @StudentId<=0 OR @GroupId IS NULL OR @GroupId<=0
       OR @SemesterId IS NULL OR @SemesterId<=0 OR @StartDate IS NULL
       OR (@EndDate IS NOT NULL AND @EndDate<@StartDate)
       OR @AdminActorId IS NULL OR @AdminActorId<=0
       THROW 53021, ''Invalid membership assignment input.'', 1;
    SET @MembershipId=NULL;
    BEGIN TRY
      BEGIN TRANSACTION;
      DECLARE @resource nvarchar(255)=N''UniCal.Membership:''+CONVERT(nvarchar(20),@StudentId)+N'':''+CONVERT(nvarchar(20),@SemesterId);
      DECLARE @lockResult int;
      EXEC @lockResult=sys.sp_getapplock @Resource=@resource,@LockMode=''Exclusive'',@LockOwner=''Transaction'',@LockTimeout=15000,@DbPrincipal=''public'';
      IF @lockResult<0 THROW 53022, ''Could not acquire membership lock; transaction aborted.'', 1;
      IF NOT EXISTS(SELECT 1 FROM dbo.Users WITH(UPDLOCK,HOLDLOCK) WHERE userId=@StudentId AND userType=''Student'')
         THROW 53023, ''Student does not exist or does not have Student role.'', 1;
      IF NOT EXISTS(SELECT 1 FROM dbo.Users WITH(UPDLOCK,HOLDLOCK) WHERE userId=@AdminActorId AND userType=''Admin'' AND accountStatus=''Active'')
         THROW 53024, ''Actor is not an active Admin.'', 1;
      IF NOT EXISTS(SELECT 1 FROM dbo.StudentGroups WITH(HOLDLOCK) WHERE groupId=@GroupId)
         THROW 53025, ''Student group does not exist.'', 1;
      IF NOT EXISTS(SELECT 1 FROM dbo.Semesters WITH(HOLDLOCK) WHERE semesterId=@SemesterId)
         THROW 53026, ''Semester does not exist.'', 1;
      /* Re-read all applicable active history only after applock. */
      IF EXISTS(SELECT 1 FROM dbo.StudentGroupMembership WITH(UPDLOCK,HOLDLOCK,INDEX(IX_StudentGroupMembership_OverlapCheck))
                WHERE studentId=@StudentId AND semesterId=@SemesterId AND isActive=1
                  AND (@EndDate IS NULL OR startDate<=@EndDate)
                  AND (endDate IS NULL OR @StartDate<=endDate))
         THROW 53027, ''Assignment overlaps an active membership period.'', 1;
      INSERT dbo.StudentGroupMembership(studentId,groupId,semesterId,startDate,endDate,isActive)
      VALUES(@StudentId,@GroupId,@SemesterId,@StartDate,@EndDate,1);
      SET @MembershipId=CONVERT(int,SCOPE_IDENTITY());
      INSERT dbo.AuditLogs(userId,action,entityType,entityId,previousValues,newValues,performedAt)
      VALUES(@AdminActorId,N''ASSIGN'',N''StudentGroupMembership'',@MembershipId,NULL,
             (SELECT @MembershipId AS membershipId,@StudentId AS studentId,@GroupId AS groupId,
                     @SemesterId AS semesterId,@StartDate AS startDate,@EndDate AS endDate,1 AS isActive
              FOR JSON PATH,WITHOUT_ARRAY_WRAPPER,INCLUDE_NULL_VALUES),SYSUTCDATETIME());
      COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
      SET @MembershipId=NULL;
      IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
      THROW;
    END CATCH;
END;');

    EXEC(N'
CREATE PROCEDURE dbo.usp_StudentGroupMembership_Transfer
    @StudentId int, @SemesterId int, @NewGroupId int, @TransferDate date,
    @AdminActorId int, @ClosedMembershipId int OUTPUT, @NewMembershipId int OUTPUT
AS
BEGIN
    SET NOCOUNT ON; SET XACT_ABORT ON;
    IF @@TRANCOUNT<>0 THROW 53030, ''Ambient transactions are unsupported.'', 1;
    IF @StudentId IS NULL OR @StudentId<=0 OR @SemesterId IS NULL OR @SemesterId<=0
       OR @NewGroupId IS NULL OR @NewGroupId<=0 OR @TransferDate IS NULL
       OR @AdminActorId IS NULL OR @AdminActorId<=0
       THROW 53031, ''Invalid membership transfer input.'', 1;
    SET @ClosedMembershipId=NULL; SET @NewMembershipId=NULL;
    BEGIN TRY
      BEGIN TRANSACTION;
      DECLARE @resource nvarchar(255)=N''UniCal.Membership:''+CONVERT(nvarchar(20),@StudentId)+N'':''+CONVERT(nvarchar(20),@SemesterId);
      DECLARE @lockResult int;
      EXEC @lockResult=sys.sp_getapplock @Resource=@resource,@LockMode=''Exclusive'',@LockOwner=''Transaction'',@LockTimeout=15000,@DbPrincipal=''public'';
      IF @lockResult<0 THROW 53032, ''Could not acquire membership lock; transaction aborted.'', 1;
      IF NOT EXISTS(SELECT 1 FROM dbo.Users WITH(UPDLOCK,HOLDLOCK) WHERE userId=@StudentId AND userType=''Student'')
         THROW 53033, ''Student does not exist or does not have Student role.'', 1;
      IF NOT EXISTS(SELECT 1 FROM dbo.Users WITH(UPDLOCK,HOLDLOCK) WHERE userId=@AdminActorId AND userType=''Admin'' AND accountStatus=''Active'')
         THROW 53034, ''Actor is not an active Admin.'', 1;
      IF NOT EXISTS(SELECT 1 FROM dbo.StudentGroups WITH(HOLDLOCK) WHERE groupId=@NewGroupId)
         THROW 53035, ''Target student group does not exist.'', 1;
      DECLARE @matches int,@oldGroupId int,@oldStart date;
      SELECT @matches=COUNT(*),@ClosedMembershipId=MIN(membershipId),
             @oldGroupId=MIN(groupId),@oldStart=MIN(startDate)
      FROM dbo.StudentGroupMembership WITH(UPDLOCK,HOLDLOCK,INDEX(IX_StudentGroupMembership_OverlapCheck))
      WHERE studentId=@StudentId AND semesterId=@SemesterId AND isActive=1
        AND startDate<=@TransferDate AND (endDate IS NULL OR endDate>=@TransferDate);
      IF @matches<>1 THROW 53036, ''Transfer date must be covered by exactly one active membership.'', 1;
      IF @oldGroupId=@NewGroupId THROW 53037, ''Transfer to the same group is not allowed.'', 1;
      IF @TransferDate<=@oldStart THROW 53038, ''Same-day transfer would create an invalid old membership interval.'', 1;
      /* The new interval is open-ended: reject any other active future row it
         would overlap, rather than truncating or rewriting unrelated history. */
      IF EXISTS(SELECT 1 FROM dbo.StudentGroupMembership WITH(UPDLOCK,HOLDLOCK,INDEX(IX_StudentGroupMembership_OverlapCheck))
                WHERE studentId=@StudentId AND semesterId=@SemesterId AND isActive=1
                  AND membershipId<>@ClosedMembershipId
                  AND (endDate IS NULL OR endDate>=@TransferDate))
         THROW 53039, ''Another active period conflicts with the proposed open-ended transfer.'', 1;
      UPDATE dbo.StudentGroupMembership SET endDate=DATEADD(day,-1,@TransferDate)
       WHERE membershipId=@ClosedMembershipId AND studentId=@StudentId AND semesterId=@SemesterId AND isActive=1;
      IF @@ROWCOUNT<>1 THROW 53040, ''Source membership changed during transfer.'', 1;
      INSERT dbo.StudentGroupMembership(studentId,groupId,semesterId,startDate,endDate,isActive)
      VALUES(@StudentId,@NewGroupId,@SemesterId,@TransferDate,NULL,1);
      SET @NewMembershipId=CONVERT(int,SCOPE_IDENTITY());
      INSERT dbo.AuditLogs(userId,action,entityType,entityId,previousValues,newValues,performedAt)
      VALUES(@AdminActorId,N''TRANSFER'',N''StudentGroupMembership'',@NewMembershipId,
             (SELECT @ClosedMembershipId AS membershipId,@StudentId AS studentId,@oldGroupId AS groupId,
                     @SemesterId AS semesterId,@oldStart AS startDate,DATEADD(day,-1,@TransferDate) AS endDate,1 AS isActive
              FOR JSON PATH,WITHOUT_ARRAY_WRAPPER,INCLUDE_NULL_VALUES),
             (SELECT @NewMembershipId AS membershipId,@StudentId AS studentId,@NewGroupId AS groupId,
                     @SemesterId AS semesterId,@TransferDate AS startDate,CAST(NULL AS date) AS endDate,1 AS isActive
              FOR JSON PATH,WITHOUT_ARRAY_WRAPPER,INCLUDE_NULL_VALUES),SYSUTCDATETIME());
      COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
      SET @ClosedMembershipId=NULL; SET @NewMembershipId=NULL;
      IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
      THROW;
    END CATCH;
END;');

    /* Permissions are intentionally NOT guessed. A separately reviewed
       deployment block must provision the dedicated application role, prove
       the application's effective role set has no broad writer/bypass role,
       DENY table INSERT/UPDATE/DELETE, and GRANT EXECUTE only on these two
       procedures. Same-owner dbo chaining is the intended path; do not use
       EXECUTE AS OWNER until principal/ownership review authorizes it.
       Candidate final statements after that gate are:
         DENY INSERT, UPDATE, DELETE ON OBJECT::dbo.StudentGroupMembership TO [reviewed app role];
         GRANT EXECUTE ON OBJECT::dbo.usp_StudentGroupMembership_Assign TO [reviewed app role];
         GRANT EXECUTE ON OBJECT::dbo.usp_StudentGroupMembership_Transfer TO [reviewed app role];
       These are deliberately comments, not executable permissions. */
    THROW 53016, 'FAIL-CLOSED: install procedures only with approved role, ownership-chain, effective-grant, and EXECUTE tests.', 1;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
