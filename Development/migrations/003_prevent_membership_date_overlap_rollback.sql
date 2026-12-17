/*
  UniCalDB migration 003 rollback — REVIEW-ONLY, FAIL-CLOSED DRAFT.

  This migration introduces controlled membership write procedures and
  prohibits application-role table DML. Dropping those procedures/permissions
  would remove the only approved write path; dropping their supporting index
  also invalidates their reviewed query plan hints. Therefore rollback MUST
  not remove these objects until a separately approved replacement controlled
  write path and effective permission set are installed and verified.

  This draft intentionally performs no destructive action. Its three expected
  hashes (overlap trigger, assignment procedure, transfer procedure) are
  explicit NULL placeholders. Even after hashes and safety preconditions are
  reviewed, the final intentional THROW keeps this draft non-executable until
  an approved replacement controlled write path and permission plan exist.

  The older migrations/003_prevent_membership_date_overlap.rollback.sql is
  retained unchanged. It predates the controlled procedures and permissions,
  expects an application-lock string in the trigger (the approved trigger has
  none), and drops the supporting index while the new procedures depend on it.
  Do not use that older draft against this design.
*/
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
GO

DECLARE @expectedOverlapTriggerHash varbinary(32) = NULL; -- REQUIRED live reviewed SHA2_256
DECLARE @expectedAssignProcedureHash varbinary(32) = NULL; -- REQUIRED live reviewed SHA2_256
DECLARE @expectedTransferProcedureHash varbinary(32) = NULL; -- REQUIRED live reviewed SHA2_256
DECLARE @actualOverlapTrigger nvarchar(max);
DECLARE @actualAssignProcedure nvarchar(max);
DECLARE @actualTransferProcedure nvarchar(max);

IF @expectedOverlapTriggerHash IS NULL OR @expectedAssignProcedureHash IS NULL
   OR @expectedTransferProcedureHash IS NULL
    THROW 53106, 'FAIL-CLOSED: capture and review deployed migration object hashes before rollback.', 1;
IF OBJECT_ID(N'dbo.StudentGroupMembership',N'U') IS NULL
   OR OBJECT_ID(N'dbo.TR_StudentGroupMembership_PreventOverlap',N'TR') IS NULL
   OR OBJECT_ID(N'dbo.usp_StudentGroupMembership_Assign',N'P') IS NULL
   OR OBJECT_ID(N'dbo.usp_StudentGroupMembership_Transfer',N'P') IS NULL
    THROW 53101, 'Migration object set is incomplete; inspect deployment state; rollback stopped.', 1;

SELECT @actualOverlapTrigger=sm.definition FROM sys.sql_modules sm
 WHERE sm.object_id=OBJECT_ID(N'dbo.TR_StudentGroupMembership_PreventOverlap',N'TR');
SELECT @actualAssignProcedure=sm.definition FROM sys.sql_modules sm
 WHERE sm.object_id=OBJECT_ID(N'dbo.usp_StudentGroupMembership_Assign',N'P');
SELECT @actualTransferProcedure=sm.definition FROM sys.sql_modules sm
 WHERE sm.object_id=OBJECT_ID(N'dbo.usp_StudentGroupMembership_Transfer',N'P');
IF @actualOverlapTrigger IS NULL OR @actualAssignProcedure IS NULL OR @actualTransferProcedure IS NULL
    THROW 53107, 'Migration definitions are unavailable for identity checks.', 1;
IF HASHBYTES('SHA2_256',CONVERT(varbinary(max),@actualOverlapTrigger))<>@expectedOverlapTriggerHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@actualAssignProcedure))<>@expectedAssignProcedureHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@actualTransferProcedure))<>@expectedTransferProcedureHash
    THROW 53108, 'Installed definitions differ from the reviewed migration; rollback stopped.', 1;

IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.StudentGroupMembership')
              AND name=N'IX_StudentGroupMembership_OverlapCheck' AND is_disabled=0)
    THROW 53102, 'Expected membership supporting index is missing or disabled.', 1;
BEGIN TRY
    BEGIN TRANSACTION;
    DECLARE @inventoryCount bigint;
    SELECT @inventoryCount=COUNT_BIG(*)
      FROM dbo.StudentGroupMembership WITH(TABLOCKX,HOLDLOCK);

    IF EXISTS(SELECT 1 FROM dbo.StudentGroupMembership a WITH(UPDLOCK,HOLDLOCK)
              JOIN dbo.StudentGroupMembership b WITH(UPDLOCK,HOLDLOCK)
                ON a.studentId=b.studentId AND a.semesterId=b.semesterId
               AND a.membershipId<b.membershipId AND a.isActive=1 AND b.isActive=1
               AND (a.endDate IS NULL OR b.startDate<=a.endDate)
               AND (b.endDate IS NULL OR a.startDate<=b.endDate))
        THROW 53105, 'Active membership overlaps exist; no enforcement may be removed.', 1;

    /* These checks are safety preconditions only; they are not an executable
       rollback. Keep the lock until the intentional fail-closed stop. */
    THROW 53120, 'FAIL-CLOSED: rollback requires approved replacement controlled procedures, compatible grants, and a reviewed rollback draft; migration 003 remains installed.', 1;
END TRY
BEGIN CATCH
    IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
