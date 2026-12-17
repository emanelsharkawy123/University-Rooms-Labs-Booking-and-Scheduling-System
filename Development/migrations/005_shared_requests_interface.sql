/*
  UniCalDB migration 005 — Shared Requests interface
  REVIEW-ONLY DRAFT. DO NOT EXECUTE OR DEPLOY.

  This draft is intentionally blocked pending M1/M2 live-definition hashes,
  effective-permission inventory, actor-identity approval, and data review.
  The checked-in JavaFX application currently connects directly with a shared
  SQL credential. A procedure parameter containing a userId does not prove a
  human identity. Do not grant this interface to that desktop principal.

  Session approval is intentionally unavailable: the checked-in schema has
  local DATE/TIME scheduling fields and no approved UTC occurrence validator
  or atomic scheduling apply interface. No procedure in this draft approves
  Session requests or changes Sessions/SessionOccurrences.

  M2 procedures own their transactions and retain their exact application
  lock contract. This migration does not wrap or replace them.
*/
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
GO

IF @@TRANCOUNT<>0
    THROW 55000, 'Ambient transaction is unsupported for this migration draft.', 1;

DECLARE @expectedM1RoleTriggerHash varbinary(32)=NULL; -- REQUIRED live reviewed SHA2_256
DECLARE @expectedM2RequestRoleTriggerHash varbinary(32)=NULL; -- REQUIRED live reviewed SHA2_256
DECLARE @expectedApplicationPrincipal sysname=NULL; -- Name alone does not prove effective permissions.
DECLARE @liveM1Trigger nvarchar(max),@liveM2Trigger nvarchar(max);

IF @expectedM1RoleTriggerHash IS NULL OR @expectedM2RequestRoleTriggerHash IS NULL
   OR @expectedApplicationPrincipal IS NULL
    THROW 55001, 'FAIL-CLOSED: obtain reviewed M1/M2 live hashes and the real application-principal permission inventory.', 1;
IF OBJECT_ID(N'dbo.Requests',N'U') IS NULL
 OR OBJECT_ID(N'dbo.SessionRequests',N'U') IS NULL
 OR OBJECT_ID(N'dbo.AdditionalSessionRequests',N'U') IS NULL
 OR OBJECT_ID(N'dbo.SessionModificationRequests',N'U') IS NULL
 OR OBJECT_ID(N'dbo.ResourceChangeRequests',N'U') IS NULL
 OR OBJECT_ID(N'dbo.OccurrenceCancellationRequests',N'U') IS NULL
 OR OBJECT_ID(N'dbo.ReplacementSessionRequests',N'U') IS NULL
 OR OBJECT_ID(N'dbo.AvailabilityChangeRequests',N'U') IS NULL
 OR OBJECT_ID(N'dbo.RequestStatusHistory',N'U') IS NULL
 OR OBJECT_ID(N'dbo.Notifications',N'U') IS NULL
 OR OBJECT_ID(N'dbo.AuditLogs',N'U') IS NULL
    THROW 55002, 'Expected shared request schema is absent; inspect the actual baseline.', 1;

SELECT @liveM1Trigger=sm.definition FROM sys.sql_modules sm
 WHERE sm.object_id=OBJECT_ID(N'dbo.TR_StudentGroupMembership_ValidateRole',N'TR');
SELECT @liveM2Trigger=sm.definition FROM sys.sql_modules sm
 WHERE sm.object_id=OBJECT_ID(N'dbo.TR_Requests_ValidateRoles',N'TR');
IF @liveM1Trigger IS NULL OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@liveM1Trigger))<>@expectedM1RoleTriggerHash
 OR @liveM2Trigger IS NULL OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@liveM2Trigger))<>@expectedM2RequestRoleTriggerHash
    THROW 55003, 'FAIL-CLOSED: deployed role-trigger definitions differ from reviewed live definitions.', 1;

/*
  Further gates intentionally remain before any DDL:
  - inventory all FKs, checks, indexes, triggers, modules, ownership, grants,
    role memberships, db_datawriter/db_owner/sysadmin membership and signing;
  - verify exactly one required subtype per request and no orphan subtype;
  - separately resolve legacy Pending Availability requests with unresolved
    SourceAvailabilityId; do not infer a source from AvailabilityChangeRequests.availabilityId;
  - verify the M2 reconciliation state and all six procedure definitions;
  - approve a trusted server identity boundary and its sole database principal;
  - approve a status-history integration for M2. M2 currently changes the
    Requests status without writing RequestStatusHistory. A generic trigger
    cannot safely attribute a withdrawal because M2 writes subtype withdrawal
    metadata after changing the shared status.

  No permission statement, EXECUTE AS, grant, deny, role membership, backfill,
  guessed object hash, or history trigger is supplied here. The present
  application still has direct writes to Users, TeachingAssignments and
  TeachingAssignmentGroups; broad write revocation would break existing
  functionality. Preserve the M3 deployment gate until those paths migrate.
*/
THROW 55004, 'FAIL-CLOSED: M3 implementation requires approved actor binding, M2 atomic status-history integration, and staged permission migration.', 1;
GO
