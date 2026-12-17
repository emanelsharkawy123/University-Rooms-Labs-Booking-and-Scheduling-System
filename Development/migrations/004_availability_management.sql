/*
  UniCalDB Migration 004 — Availability Management
  REVIEW DRAFT ONLY. DO NOT EXECUTE OR DEPLOY.

  This draft is intentionally fail-closed and is not executable as supplied.
  Static-review blockers (NULL hashes, review flags, empty legacy map, and the
  execution-approval flag below) are separate from the migration logic. Their
  resolution requires a separately authorized live inventory, manual mapping
  review, M3 permission/interface approval, and explicit authorization to
  prepare an executable migration. Do not flip gates based on this source file.
  It does not assume the deployed
  schema, trigger definitions, availability rows, shared Requests permissions,
  or legacy DATE semantics match UniCalSQLFinalVersion.sql. Legacy DATE values
  are inclusive Cairo-local calendar-date projections only; UTC boundaries are
  authoritative for version selection and overlap. Historical UTC mapping stays
  manual and evidence-backed. New-version DATE projections use Egypt Standard
  Time (Africa/Cairo): the local date at UTC start and, for finite end, the
  local date of the final 100-nanosecond instant before exclusive UTC end.

  Application-lock contract for every availability-chain mutation:
    Resource = UniCal.Availability:<instructorId>
    Exclusive / public / Transaction / 15000 ms
  Procedures own their transaction and reject ambient transactions. Locks are
  acquired before reading the chain; decision preliminary lookups are unlocked.
*/
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
GO

/* This migration owns its transaction and does not support an ambient one. */
IF @@TRANCOUNT<>0
    THROW 54000, 'Ambient transaction is unsupported for this migration draft.', 1;

/* ---------- Fail-closed live-inventory gates ---------- */
DECLARE @expectedAvailabilitySlotsTriggerHash varbinary(32) = NULL; -- REQUIRED deployed definition hash
DECLARE @expectedProposedSlotsTriggerHash varbinary(32) = NULL;      -- REQUIRED deployed definition hash
DECLARE @expectedRequestsRoleTriggerHash varbinary(32) = NULL;       -- REQUIRED deployed definition hash
DECLARE @expectedAvailabilityCheckDefinitionsReviewed bit=0;          -- Verify exact day/time check expressions live
DECLARE @legacyBoundaryReviewApproved bit = 0;                       -- Manual per-row DATE interpretation required
DECLARE @m3PermissionReviewApproved bit = 0;                          -- Shared Requests plus evidence-table security review
DECLARE @migrationExecutionApproved bit = 0;                          -- Remains 0 in this review draft

/* The map is populated only at the marked in-transaction input point below,
   after the migration acquires its table locks. */
CREATE TABLE #M2LegacyAvailabilityBoundaryMap
(
    availabilityId int NOT NULL PRIMARY KEY,
    effectiveFromUtc datetime2(7) NOT NULL,
    effectiveToUtc datetime2(7) NULL,
    mappingEvidence nvarchar(1000) NOT NULL
      CONSTRAINT CK_M2LegacyAvailabilityBoundaryMap_Evidence CHECK(LEN(LTRIM(RTRIM(mappingEvidence)))>0),
    reviewedByAdminId int NOT NULL,
    reviewedAtUtc datetime2(7) NOT NULL
);

IF @expectedAvailabilitySlotsTriggerHash IS NULL
 OR @expectedProposedSlotsTriggerHash IS NULL
 OR @expectedRequestsRoleTriggerHash IS NULL
    THROW 54001, 'FAIL-CLOSED: inspect and approve deployed trigger definitions before M2.', 1;
IF @legacyBoundaryReviewApproved<>1
    THROW 54002, 'FAIL-CLOSED: classify legacy DATE boundaries per availability row; do not guess UTC values.', 1;
IF NOT EXISTS(SELECT 1 FROM sys.time_zone_info WHERE name=N'Egypt Standard Time')
    THROW 54002, 'FAIL-CLOSED: SQL Server does not expose the approved Egypt Standard Time timezone.', 1;
IF @m3PermissionReviewApproved<>1
    THROW 54003, 'FAIL-CLOSED: approve M3 Requests interfaces and deployment permissions, including evidence-table protection, before enabling writes.', 1;
IF @expectedAvailabilityCheckDefinitionsReviewed<>1
    THROW 54003, 'FAIL-CLOSED: verify deployed availability day/time CHECK definitions and trust state.', 1;
IF OBJECT_ID(N'dbo.WeeklyAvailabilities',N'U') IS NULL
 OR OBJECT_ID(N'dbo.AvailabilitySlots',N'U') IS NULL
 OR OBJECT_ID(N'dbo.AvailabilityChangeRequests',N'U') IS NULL
 OR OBJECT_ID(N'dbo.ProposedAvailabilitySlots',N'U') IS NULL
 OR OBJECT_ID(N'dbo.Requests',N'U') IS NULL
 OR OBJECT_ID(N'dbo.Users',N'U') IS NULL
    THROW 54004, 'Expected M2 baseline tables were not found.', 1;
IF OBJECT_ID(N'dbo.AvailabilityRequestReconciliations',N'U') IS NOT NULL
 OR OBJECT_ID(N'dbo.usp_WeeklyAvailability_SubmitInitial',N'P') IS NOT NULL
 OR OBJECT_ID(N'dbo.usp_AvailabilityChangeRequest_Submit',N'P') IS NOT NULL
 OR OBJECT_ID(N'dbo.usp_AvailabilityChangeRequest_Approve',N'P') IS NOT NULL
 OR OBJECT_ID(N'dbo.usp_AvailabilityChangeRequest_Reject',N'P') IS NOT NULL
 OR OBJECT_ID(N'dbo.usp_AvailabilityChangeRequest_Withdraw',N'P') IS NOT NULL
 OR OBJECT_ID(N'dbo.usp_AvailabilityChangeRequest_ReconcileStale',N'P') IS NOT NULL
 OR OBJECT_ID(N'dbo.vw_AdminActionableAvailabilityChangeRequests',N'V') IS NOT NULL
 OR OBJECT_ID(N'dbo.vw_AvailabilityChangeRequestHistory',N'V') IS NOT NULL
 OR OBJECT_ID(N'dbo.TR_WeeklyAvailabilities_PreventOverlap',N'TR') IS NOT NULL
 OR OBJECT_ID(N'dbo.TR_WeeklyAvailabilities_Immutable',N'TR') IS NOT NULL
 OR OBJECT_ID(N'dbo.TR_WeeklyAvailabilities_NoDelete',N'TR') IS NOT NULL
 OR OBJECT_ID(N'dbo.TR_AvailabilitySlots_Immutable',N'TR') IS NOT NULL
 OR OBJECT_ID(N'dbo.TR_ProposedAvailabilitySlots_Immutable',N'TR') IS NOT NULL
 OR OBJECT_ID(N'dbo.TR_AvailabilityChangeRequests_SourceImmutable',N'TR') IS NOT NULL
 OR OBJECT_ID(N'dbo.TR_AvailabilityChangeRequests_NoDelete',N'TR') IS NOT NULL
 OR OBJECT_ID(N'dbo.TR_AvailabilityRequestReconciliations_Immutable',N'TR') IS NOT NULL
  OR OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence',N'U') IS NOT NULL
  OR OBJECT_ID(N'dbo.TR_AvailabilityBoundaryMigrationEvidence_Immutable',N'TR') IS NOT NULL
 OR TYPE_ID(N'dbo.AvailabilitySlotInput') IS NOT NULL
    THROW 54005, 'One or more M2 objects already exist; inventory before proceeding.', 1;
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities')
              AND name=N'UX_WeeklyAvailabilities_Current' AND is_unique=1 AND has_filter=1
              AND filter_definition LIKE N'%isCurrent%1%')
    THROW 54006, 'The expected current-version filtered unique index is absent or differs.', 1;
DECLARE @currentIndexFilter nvarchar(4000);
SELECT @currentIndexFilter=filter_definition FROM sys.indexes
 WHERE object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities') AND name=N'UX_WeeklyAvailabilities_Current';
SET @currentIndexFilter=REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(@currentIndexFilter,
    N'[',N''),N']',N''),N'(',N''),N')',N''),N' ',N''),NCHAR(9),N'');
IF @currentIndexFilter<>N'isCurrent=1'
    THROW 54006, 'The current-version unique index filter must apply exactly to isCurrent=1.', 1;
DECLARE @currentIndexId int=INDEXPROPERTY(OBJECT_ID(N'dbo.WeeklyAvailabilities'),N'UX_WeeklyAvailabilities_Current',N'IndexId');
IF @currentIndexId IS NULL
 OR (SELECT COUNT(*) FROM sys.index_columns WHERE object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities')
      AND index_id=@currentIndexId AND key_ordinal>0)<>1
 OR NOT EXISTS(SELECT 1 FROM sys.index_columns ic JOIN sys.columns c
      ON c.object_id=ic.object_id AND c.column_id=ic.column_id
      WHERE ic.object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities') AND ic.index_id=@currentIndexId
        AND ic.key_ordinal=1 AND c.name=N'instructorId')
    THROW 54006, 'Current-version index key is not exactly instructorId.', 1;

/* Validate exact existing slot/request trigger identities using the hashes
   above, and verify enabled AFTER INSERT,UPDATE events. These source-defined
   trigger bodies are not proof of deployed bodies. */
DECLARE @slotsDefinition nvarchar(max),@proposedDefinition nvarchar(max),@requestRoleDefinition nvarchar(max);
SELECT @slotsDefinition=definition FROM sys.sql_modules
 WHERE object_id=OBJECT_ID(N'dbo.TR_AvailabilitySlots_PreventOverlap',N'TR');
SELECT @proposedDefinition=definition FROM sys.sql_modules
 WHERE object_id=OBJECT_ID(N'dbo.TR_ProposedAvailabilitySlots_PreventOverlap',N'TR');
SELECT @requestRoleDefinition=definition FROM sys.sql_modules
 WHERE object_id=OBJECT_ID(N'dbo.TR_Requests_ValidateRoles',N'TR');
IF @slotsDefinition IS NULL OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@slotsDefinition))<>@expectedAvailabilitySlotsTriggerHash
 OR @proposedDefinition IS NULL OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@proposedDefinition))<>@expectedProposedSlotsTriggerHash
 OR @requestRoleDefinition IS NULL OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@requestRoleDefinition))<>@expectedRequestsRoleTriggerHash
    THROW 54007, 'A deployed trigger is missing or differs from its separately reviewed baseline.', 1;
IF NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilitySlots')
              AND name=N'CK_AvailabilitySlots_Day' AND is_disabled=0 AND is_not_trusted=0)
 OR NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilitySlots')
              AND name=N'CK_AvailabilitySlots_Time' AND is_disabled=0 AND is_not_trusted=0)
 OR NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.ProposedAvailabilitySlots')
              AND name=N'CK_ProposedSlots_Day' AND is_disabled=0 AND is_not_trusted=0)
 OR NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.ProposedAvailabilitySlots')
              AND name=N'CK_ProposedSlots_Time' AND is_disabled=0 AND is_not_trusted=0)
    THROW 54007, 'Availability or proposed-slot checks are absent, disabled, or untrusted.', 1;
IF EXISTS(SELECT 1 FROM sys.triggers t WHERE t.object_id IN
   (OBJECT_ID(N'dbo.TR_AvailabilitySlots_PreventOverlap',N'TR'),
    OBJECT_ID(N'dbo.TR_ProposedAvailabilitySlots_PreventOverlap',N'TR'),
    OBJECT_ID(N'dbo.TR_Requests_ValidateRoles',N'TR'))
   AND (t.is_disabled=1 OR t.is_instead_of_trigger=1))
 OR (SELECT COUNT(*) FROM sys.trigger_events WHERE object_id=OBJECT_ID(N'dbo.TR_AvailabilitySlots_PreventOverlap',N'TR'))<>2
 OR (SELECT COUNT(*) FROM sys.trigger_events WHERE object_id=OBJECT_ID(N'dbo.TR_ProposedAvailabilitySlots_PreventOverlap',N'TR'))<>2
 OR (SELECT COUNT(*) FROM sys.trigger_events WHERE object_id=OBJECT_ID(N'dbo.TR_Requests_ValidateRoles',N'TR'))<>2
    THROW 54007, 'A required existing trigger is disabled or has unexpected trigger events.', 1;

/* Metadata gates: preserve the existing DATE column names and dependencies;
   reject unexpected UTC columns or migration objects before altering schema. */
IF EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities')
          AND name IN(N'effectiveFromUtc',N'effectiveToUtc'))
    THROW 54010, 'Unexpected UTC boundary columns exist; inspect migration state before continuing.', 1;
IF (SELECT COUNT(*) FROM sys.columns c JOIN sys.types t ON t.user_type_id=c.user_type_id
    WHERE c.object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities')
      AND ((c.name=N'effectiveFrom' AND t.name=N'date' AND c.is_nullable=0)
        OR (c.name=N'effectiveTo' AND t.name=N'date' AND c.is_nullable=1)))<>2
    THROW 54010, 'Legacy DATE boundary columns differ from the reviewed baseline; inspect deployed dependencies and schema.', 1;
/* Explicitly inspect defaults. Presence alone does not authorize relying on a default:
   its expression could use the SQL Server machine date or encode unknown semantics. */
DECLARE @legacyEffectiveFromDefault nvarchar(max),@legacyEffectiveFromDefaultObjectId int;
SELECT @legacyEffectiveFromDefaultObjectId=c.default_object_id,
       @legacyEffectiveFromDefault=OBJECT_DEFINITION(c.default_object_id)
  FROM sys.columns c
  WHERE c.object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities') AND c.name=N'effectiveFrom';
IF ISNULL(@legacyEffectiveFromDefaultObjectId,0)<>0
    PRINT 'NOTICE: effectiveFrom has a default constraint; its expression is inspected but M2 explicitly supplies the approved Cairo-local projection.';
ELSE
    PRINT 'NOTICE: effectiveFrom has no default constraint; M2 explicitly supplies the approved Cairo-local projection.';
IF EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests')
          AND name IN(N'SourceAvailabilityId',N'ResultAvailabilityId',N'WithdrawnByInstructorId',N'WithdrawnAt'))
    THROW 54010, 'Unexpected availability request columns exist; inspect migration state before continuing.', 1;
IF OBJECT_ID(N'dbo.CK_WeeklyAvailabilities_VersionState',N'C') IS NOT NULL
 OR OBJECT_ID(N'dbo.CK_AvailabilityChangeRequests_WithdrawalPair',N'C') IS NOT NULL
 OR OBJECT_ID(N'dbo.CK_AvailabilityChangeRequests_SourceResultDifferent',N'C') IS NOT NULL
 OR OBJECT_ID(N'dbo.FK_AvailabilityChangeRequests_SourceAvailability',N'F') IS NOT NULL
 OR OBJECT_ID(N'dbo.FK_AvailabilityChangeRequests_ResultAvailability',N'F') IS NOT NULL
 OR OBJECT_ID(N'dbo.FK_AvailabilityChangeRequests_WithdrawnByInstructor',N'F') IS NOT NULL
    THROW 54010, 'Unexpected M2 constraints or indexes exist; inspect migration state before continuing.', 1;
IF EXISTS(SELECT 1 FROM sys.indexes WHERE
   (object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities') AND name=N'IX_WeeklyAvailabilities_Instructor_EffectivePeriod')
   OR (object_id=OBJECT_ID(N'dbo.AvailabilitySlots') AND name=N'UX_AvailabilitySlots_Version_Day_Start')
   OR (object_id=OBJECT_ID(N'dbo.ProposedAvailabilitySlots') AND name=N'UX_ProposedAvailabilitySlots_Request_Day_Start'))
    THROW 54010, 'Unexpected M2 indexes exist; inspect migration state before continuing.', 1;

/* Add independent UTC boundary columns. Never rename, overwrite, or convert
   the legacy DATE columns; explicit per-row evidence supplies UTC values. */
BEGIN TRY
    BEGIN TRANSACTION;

    /* One-time migration lock order: Users, then WeeklyAvailabilities; this
       fixed order is specific to the migration's two-table exclusive lock set.
       TABLOCKX is held to transaction end; conflicting existing writers may
       delay acquisition and later writers will block. Run only in an authorized
       maintenance window. Any acquisition/validation failure enters CATCH and
       rolls back this migration transaction. */
    DECLARE @lockedAvailabilityCount bigint,@lockedUserCount bigint;
    SELECT @lockedUserCount=COUNT_BIG(*)
      FROM dbo.Users WITH(TABLOCKX,HOLDLOCK);
    SELECT @lockedAvailabilityCount=COUNT_BIG(*)
      FROM dbo.WeeklyAvailabilities WITH(TABLOCKX,HOLDLOCK);

    /* ---------- Explicit manual UTC mapping input (intentionally empty) ----------
       If a separately authorized executable-migration preparation is approved,
       supply one row per existing availabilityId here, inside this transaction
       and after both locks are held. Replace this comment with INSERT statements
       containing only individually evidenced values; do not add sample values.
       Do not cast, combine, or infer UTC boundaries from legacy DATE columns.
       Supply mappingEvidence, an actual Admin userId, and the recorded UTC review
       timestamp from the authorized review record. dbo.Users role/account state
       is checked below; SQL does not authenticate who prepared the input.
       The timestamp must not be generated as a substitute for the recorded time.

       Input shape (placeholder only; never execute this line):
         INSERT #M2LegacyAvailabilityBoundaryMap
           (availabilityId,effectiveFromUtc,effectiveToUtc,mappingEvidence,reviewedByAdminId,reviewedAtUtc)
         VALUES (<reviewed id>,<reviewed UTC start>,<reviewed UTC end or NULL>,<evidence reference>,<Admin userId>,<recorded UTC review timestamp>);

       The PK rejects duplicate IDs. Gates below reject missing/unknown IDs,
       blank evidence, invalid intervals, open/finite or current-state changes,
       and overlaps; historical gaps remain. No input is supplied in this draft.
    */

    /* All mapping and reviewer checks now run under those transaction-held
       locks, before persistent schema/data changes. */
    /* Pending legacy requests without an evidenced immutable source have no
       approved automatic disposition. Block before any persistent DDL/data
       change; do not infer SourceAvailabilityId from legacy availabilityId. */
    IF EXISTS(SELECT 1 FROM dbo.Requests r
              JOIN dbo.AvailabilityChangeRequests acr ON acr.requestId=r.requestId
              WHERE r.status='Pending')
        THROW 54008, 'FAIL-CLOSED: manually resolve each Pending legacy Availability request with an independently reviewed source or approved disposition before M2.', 1;
    IF EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities wa
              LEFT JOIN #M2LegacyAvailabilityBoundaryMap m ON m.availabilityId=wa.availabilityId
              WHERE m.availabilityId IS NULL)
        THROW 54008, 'Every legacy availability requires a manually evidenced UTC boundary mapping.', 1;
    IF EXISTS(SELECT 1 FROM #M2LegacyAvailabilityBoundaryMap m
              LEFT JOIN dbo.WeeklyAvailabilities wa ON wa.availabilityId=m.availabilityId
              WHERE wa.availabilityId IS NULL
                 OR (m.effectiveToUtc IS NOT NULL AND m.effectiveToUtc<=m.effectiveFromUtc))
        THROW 54009, 'Legacy mapping contains an unknown row or invalid half-open interval.', 1;
    IF EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities wa
              JOIN #M2LegacyAvailabilityBoundaryMap m ON m.availabilityId=wa.availabilityId
              WHERE (wa.effectiveTo IS NULL AND m.effectiveToUtc IS NOT NULL)
                  OR (wa.effectiveTo IS NOT NULL AND m.effectiveToUtc IS NULL)
                  OR (wa.isCurrent=1 AND m.effectiveToUtc IS NOT NULL)
                  OR (wa.isCurrent=0 AND m.effectiveToUtc IS NULL)
                  OR wa.effectiveFrom<>CONVERT(date,(m.effectiveFromUtc AT TIME ZONE 'UTC') AT TIME ZONE 'Egypt Standard Time')
                  OR (m.effectiveToUtc IS NOT NULL AND wa.effectiveTo<>
                      CONVERT(date,(DATEADD(nanosecond,-100,m.effectiveToUtc) AT TIME ZONE 'UTC') AT TIME ZONE 'Egypt Standard Time')))
        THROW 54010, 'Legacy DATE projection, current/open state, and manually mapped UTC boundaries disagree; manually reconcile before M2.', 1;
    IF EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities a JOIN dbo.WeeklyAvailabilities b
              ON a.instructorId=b.instructorId AND a.availabilityId<b.availabilityId
              JOIN #M2LegacyAvailabilityBoundaryMap ma ON ma.availabilityId=a.availabilityId
              JOIN #M2LegacyAvailabilityBoundaryMap mb ON mb.availabilityId=b.availabilityId
              WHERE ma.effectiveFromUtc<COALESCE(mb.effectiveToUtc,CONVERT(datetime2(7),'9999-12-31T23:59:59.9999999',126))
                AND mb.effectiveFromUtc<COALESCE(ma.effectiveToUtc,CONVERT(datetime2(7),'9999-12-31T23:59:59.9999999',126)))
        THROW 54010, 'Reviewed UTC mappings overlap for an instructor; reconcile before schema changes.', 1;
    IF EXISTS(SELECT 1 FROM #M2LegacyAvailabilityBoundaryMap m
              LEFT JOIN dbo.Users u ON u.userId=m.reviewedByAdminId
              WHERE u.userId IS NULL OR u.accountStatus<>'Active' OR u.userType<>'Admin'
                 OR m.reviewedAtUtc>SYSUTCDATETIME())
        THROW 54010, 'Every UTC mapping requires a valid active Admin reviewer and a non-future recorded UTC review time.', 1;
    IF EXISTS(SELECT 1 FROM dbo.AvailabilityChangeRequests acr WHERE acr.availabilityId IS NOT NULL)
        PRINT 'NOTICE: legacy availabilityId values are preserved and are NOT copied to Source/Result references.';

    IF OBJECT_ID(N'dbo.CK_WeeklyAvailabilities_Dates',N'C') IS NULL
        THROW 54011, 'Expected legacy availability date constraint is missing; review the deployed definition.', 1;
    ALTER TABLE dbo.WeeklyAvailabilities ADD effectiveFromUtc datetime2(7) NULL,effectiveToUtc datetime2(7) NULL;

    /* Durable, append-only evidence is written in the same transaction as the
       UTC boundary population. Reviewer and review time come from the explicit
       per-row input; neither is generated or inferred by the migration. */
    CREATE TABLE dbo.AvailabilityBoundaryMigrationEvidence
    (
      availabilityId int NOT NULL CONSTRAINT PK_AvailabilityBoundaryMigrationEvidence PRIMARY KEY,
      approvedEffectiveFromUtc datetime2(7) NOT NULL,
      approvedEffectiveToUtc datetime2(7) NULL,
      mappingEvidence nvarchar(1000) NOT NULL,
      reviewedByAdminId int NOT NULL,
      reviewedAtUtc datetime2(7) NOT NULL,
      CONSTRAINT CK_AvailabilityBoundaryMigrationEvidence_Evidence
        CHECK(LEN(LTRIM(RTRIM(mappingEvidence)))>0),
      CONSTRAINT CK_AvailabilityBoundaryMigrationEvidence_Period
        CHECK(approvedEffectiveToUtc IS NULL OR approvedEffectiveToUtc>approvedEffectiveFromUtc),
      CONSTRAINT FK_AvailabilityBoundaryMigrationEvidence_Availability
        FOREIGN KEY(availabilityId) REFERENCES dbo.WeeklyAvailabilities(availabilityId),
      CONSTRAINT FK_AvailabilityBoundaryMigrationEvidence_Reviewer
        FOREIGN KEY(reviewedByAdminId) REFERENCES dbo.Users(userId)
    );

    /* Revalidate the exact locked key sets and approval inputs immediately
       before evidence insertion. Table X locks remain held from preflight. */
    IF EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities wa
              LEFT JOIN #M2LegacyAvailabilityBoundaryMap m ON m.availabilityId=wa.availabilityId
              WHERE m.availabilityId IS NULL)
       OR EXISTS(SELECT 1 FROM #M2LegacyAvailabilityBoundaryMap m
                 LEFT JOIN dbo.WeeklyAvailabilities wa ON wa.availabilityId=m.availabilityId
                 LEFT JOIN dbo.Users u ON u.userId=m.reviewedByAdminId
                 WHERE wa.availabilityId IS NULL OR u.userId IS NULL
                    OR u.accountStatus<>'Active' OR u.userType<>'Admin'
                    OR m.reviewedAtUtc>SYSUTCDATETIME()
                    OR (m.effectiveToUtc IS NOT NULL AND m.effectiveToUtc<=m.effectiveFromUtc)
                    OR (wa.effectiveTo IS NULL AND m.effectiveToUtc IS NOT NULL)
                    OR (wa.effectiveTo IS NOT NULL AND m.effectiveToUtc IS NULL)
                    OR (wa.isCurrent=1 AND m.effectiveToUtc IS NOT NULL)
                     OR (wa.isCurrent=0 AND m.effectiveToUtc IS NULL)
                     OR wa.effectiveFrom<>CONVERT(date,(m.effectiveFromUtc AT TIME ZONE 'UTC') AT TIME ZONE 'Egypt Standard Time')
                     OR (m.effectiveToUtc IS NOT NULL AND wa.effectiveTo<>
                         CONVERT(date,(DATEADD(nanosecond,-100,m.effectiveToUtc) AT TIME ZONE 'UTC') AT TIME ZONE 'Egypt Standard Time')))
       OR EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities a JOIN dbo.WeeklyAvailabilities b
                 ON a.instructorId=b.instructorId AND a.availabilityId<b.availabilityId
                 JOIN #M2LegacyAvailabilityBoundaryMap ma ON ma.availabilityId=a.availabilityId
                 JOIN #M2LegacyAvailabilityBoundaryMap mb ON mb.availabilityId=b.availabilityId
                 WHERE ma.effectiveFromUtc<COALESCE(mb.effectiveToUtc,CONVERT(datetime2(7),'9999-12-31T23:59:59.9999999',126))
                   AND mb.effectiveFromUtc<COALESCE(ma.effectiveToUtc,CONVERT(datetime2(7),'9999-12-31T23:59:59.9999999',126)))
        THROW 54010, 'Locked legacy mapping/reviewer inputs changed or failed revalidation before evidence insertion.', 1;

    EXEC(N'
CREATE TRIGGER dbo.TR_AvailabilityBoundaryMigrationEvidence_Immutable ON dbo.AvailabilityBoundaryMigrationEvidence
AFTER UPDATE,DELETE AS
BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM inserted) OR EXISTS(SELECT 1 FROM deleted)
 BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54028,''Availability boundary migration evidence is append-only.'',1; END; END;');
    INSERT dbo.AvailabilityBoundaryMigrationEvidence
      (availabilityId,approvedEffectiveFromUtc,approvedEffectiveToUtc,mappingEvidence,reviewedByAdminId,reviewedAtUtc)
      SELECT availabilityId,effectiveFromUtc,effectiveToUtc,mappingEvidence,reviewedByAdminId,reviewedAtUtc
        FROM #M2LegacyAvailabilityBoundaryMap;

    IF EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities wa
              LEFT JOIN dbo.AvailabilityBoundaryMigrationEvidence e ON e.availabilityId=wa.availabilityId
              LEFT JOIN #M2LegacyAvailabilityBoundaryMap m ON m.availabilityId=wa.availabilityId
              WHERE e.availabilityId IS NULL OR m.availabilityId IS NULL
                 OR e.approvedEffectiveFromUtc<>m.effectiveFromUtc
                 OR ISNULL(e.approvedEffectiveToUtc,CONVERT(datetime2(7),'0001-01-01T00:00:00',126))
                    <>ISNULL(m.effectiveToUtc,CONVERT(datetime2(7),'0001-01-01T00:00:00',126))
                 OR e.mappingEvidence<>m.mappingEvidence OR e.reviewedByAdminId<>m.reviewedByAdminId
                 OR e.reviewedAtUtc<>m.reviewedAtUtc)
       OR EXISTS(SELECT 1 FROM dbo.AvailabilityBoundaryMigrationEvidence e
                 LEFT JOIN dbo.WeeklyAvailabilities wa ON wa.availabilityId=e.availabilityId
                 WHERE wa.availabilityId IS NULL)
       OR EXISTS(SELECT 1 FROM dbo.AvailabilityBoundaryMigrationEvidence e
                 LEFT JOIN dbo.Users u ON u.userId=e.reviewedByAdminId
                 WHERE u.userId IS NULL OR u.accountStatus<>'Active' OR u.userType<>'Admin'
                    OR e.reviewedAtUtc>SYSUTCDATETIME())
        THROW 54010, 'Durable evidence, reviewer, and map do not match the locked availability set.', 1;

    UPDATE wa SET effectiveFromUtc=e.approvedEffectiveFromUtc,effectiveToUtc=e.approvedEffectiveToUtc
      FROM dbo.WeeklyAvailabilities wa JOIN dbo.AvailabilityBoundaryMigrationEvidence e
        ON e.availabilityId=wa.availabilityId;
    DECLARE @availabilityRowsUpdated int=@@ROWCOUNT;
    DECLARE @availabilityRowsExpected int;
    SELECT @availabilityRowsExpected=COUNT(*) FROM dbo.WeeklyAvailabilities;
    IF @availabilityRowsUpdated<>@availabilityRowsExpected
       THROW 54010, 'UTC boundary population did not update every availability version.', 1;
    IF EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities wa
              JOIN dbo.AvailabilityBoundaryMigrationEvidence e ON e.availabilityId=wa.availabilityId
              WHERE wa.effectiveFromUtc<>e.approvedEffectiveFromUtc
                 OR ISNULL(wa.effectiveToUtc,CONVERT(datetime2(7),'0001-01-01T00:00:00',126))
                    <>ISNULL(e.approvedEffectiveToUtc,CONVERT(datetime2(7),'0001-01-01T00:00:00',126)))
        THROW 54010, 'Populated UTC boundaries do not match durable evidence.', 1;
    ALTER TABLE dbo.WeeklyAvailabilities ALTER COLUMN effectiveFromUtc datetime2(7) NOT NULL;

    ALTER TABLE dbo.WeeklyAvailabilities ADD CONSTRAINT CK_WeeklyAvailabilities_VersionState
      CHECK ((isCurrent=1 AND effectiveToUtc IS NULL)
          OR (isCurrent=0 AND effectiveToUtc IS NOT NULL AND effectiveToUtc>effectiveFromUtc));

    CREATE INDEX IX_WeeklyAvailabilities_Instructor_EffectivePeriod
      ON dbo.WeeklyAvailabilities(instructorId,effectiveFromUtc,effectiveToUtc) INCLUDE(isCurrent);
    CREATE UNIQUE INDEX UX_AvailabilitySlots_Version_Day_Start
      ON dbo.AvailabilitySlots(availabilityId,dayOfWeek,startTime) INCLUDE(endTime);
    CREATE UNIQUE INDEX UX_ProposedAvailabilitySlots_Request_Day_Start
      ON dbo.ProposedAvailabilitySlots(requestId,dayOfWeek,startTime) INCLUDE(endTime);

    IF EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities a JOIN dbo.WeeklyAvailabilities b
      ON a.instructorId=b.instructorId AND a.availabilityId<b.availabilityId
     AND a.effectiveFromUtc<COALESCE(b.effectiveToUtc,CONVERT(datetime2(7),'9999-12-31T23:59:59.9999999',126))
     AND b.effectiveFromUtc<COALESCE(a.effectiveToUtc,CONVERT(datetime2(7),'9999-12-31T23:59:59.9999999',126)))
      THROW 54012, 'Existing mapped availability versions overlap; reconcile before M2.', 1;
    IF EXISTS(SELECT 1 FROM dbo.AvailabilitySlots a JOIN dbo.AvailabilitySlots b
      ON a.availabilityId=b.availabilityId AND a.dayOfWeek=b.dayOfWeek AND a.slotId<b.slotId
     AND a.startTime<b.endTime AND b.startTime<a.endTime)
      THROW 54013, 'Existing availability slots overlap; reconcile before M2.', 1;
    IF EXISTS(SELECT 1 FROM dbo.ProposedAvailabilitySlots a JOIN dbo.ProposedAvailabilitySlots b
      ON a.requestId=b.requestId AND a.dayOfWeek=b.dayOfWeek AND a.proposedSlotId<b.proposedSlotId
     AND a.startTime<b.endTime AND b.startTime<a.endTime)
      THROW 54014, 'Existing proposed slots overlap; reconcile before M2.', 1;

    IF NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests')
                  AND name=N'FK_AvailabilityChangeRequests_Requests' AND is_disabled=0 AND is_not_trusted=0)
    BEGIN
      IF EXISTS(SELECT 1 FROM dbo.AvailabilityChangeRequests acr LEFT JOIN dbo.Requests r ON r.requestId=acr.requestId
                WHERE r.requestId IS NULL)
        THROW 54015, 'Orphan availability request subtypes require reconciliation before adding the shared Requests FK.', 1;
      ALTER TABLE dbo.AvailabilityChangeRequests WITH CHECK ADD CONSTRAINT FK_AvailabilityChangeRequests_Requests
        FOREIGN KEY(requestId) REFERENCES dbo.Requests(requestId);
    END;

    ALTER TABLE dbo.AvailabilityChangeRequests ADD
      SourceAvailabilityId int NULL,
      ResultAvailabilityId int NULL,
      WithdrawnByInstructorId int NULL,
      WithdrawnAt datetime2(7) NULL;
    ALTER TABLE dbo.AvailabilityChangeRequests WITH CHECK ADD CONSTRAINT FK_AvailabilityChangeRequests_SourceAvailability
      FOREIGN KEY(SourceAvailabilityId) REFERENCES dbo.WeeklyAvailabilities(availabilityId);
    ALTER TABLE dbo.AvailabilityChangeRequests WITH CHECK ADD CONSTRAINT FK_AvailabilityChangeRequests_ResultAvailability
      FOREIGN KEY(ResultAvailabilityId) REFERENCES dbo.WeeklyAvailabilities(availabilityId);
    ALTER TABLE dbo.AvailabilityChangeRequests WITH CHECK ADD CONSTRAINT FK_AvailabilityChangeRequests_WithdrawnByInstructor
      FOREIGN KEY(WithdrawnByInstructorId) REFERENCES dbo.Users(userId);
    ALTER TABLE dbo.AvailabilityChangeRequests ADD CONSTRAINT CK_AvailabilityChangeRequests_SourceResultDifferent
      CHECK(ResultAvailabilityId IS NULL OR (SourceAvailabilityId IS NOT NULL AND ResultAvailabilityId<>SourceAvailabilityId));
    ALTER TABLE dbo.AvailabilityChangeRequests ADD CONSTRAINT CK_AvailabilityChangeRequests_WithdrawalPair
      CHECK((WithdrawnByInstructorId IS NULL AND WithdrawnAt IS NULL)
         OR (WithdrawnByInstructorId IS NOT NULL AND WithdrawnAt IS NOT NULL));

    CREATE TABLE dbo.AvailabilityRequestReconciliations
    (
      requestId int NOT NULL CONSTRAINT PK_AvailabilityRequestReconciliations PRIMARY KEY,
      reconciliationType varchar(30) NOT NULL,
      reconciledByAdminId int NOT NULL,
      reconciledAt datetime2(7) NOT NULL,
      reason nvarchar(1000) NOT NULL,
      sourceAvailabilityIdAtReconciliation int NOT NULL,
      currentAvailabilityIdAtReconciliation int NULL,
      CONSTRAINT CK_AvailabilityRequestReconciliations_Type CHECK(reconciliationType='StaleSource'),
      CONSTRAINT CK_AvailabilityRequestReconciliations_Reason CHECK(LEN(LTRIM(RTRIM(reason)))>0),
      CONSTRAINT FK_AvailabilityRequestReconciliations_Request FOREIGN KEY(requestId)
        REFERENCES dbo.AvailabilityChangeRequests(requestId),
      CONSTRAINT FK_AvailabilityRequestReconciliations_Admin FOREIGN KEY(reconciledByAdminId)
        REFERENCES dbo.Users(userId),
      CONSTRAINT FK_AvailabilityRequestReconciliations_Source FOREIGN KEY(sourceAvailabilityIdAtReconciliation)
        REFERENCES dbo.WeeklyAvailabilities(availabilityId),
      CONSTRAINT FK_AvailabilityRequestReconciliations_Current FOREIGN KEY(currentAvailabilityIdAtReconciliation)
        REFERENCES dbo.WeeklyAvailabilities(availabilityId)
    );

    /* Cross-row overlap is not enforceable by a CHECK constraint. The trigger
       detects conflicts among changed instructors; all normal writers also
       serialize before DML using the instructor application lock. */
    EXEC(N'
CREATE TRIGGER dbo.TR_WeeklyAvailabilities_PreventOverlap ON dbo.WeeklyAvailabilities
AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 DECLARE @I TABLE(instructorId int PRIMARY KEY);
 INSERT @I SELECT instructorId FROM inserted UNION SELECT instructorId FROM deleted;
 DECLARE @MaxUtc datetime2(7)=CONVERT(datetime2(7),''9999-12-31T23:59:59.9999999'',126);
 IF EXISTS(
   SELECT 1 FROM dbo.WeeklyAvailabilities a WITH(UPDLOCK,HOLDLOCK,INDEX(IX_WeeklyAvailabilities_Instructor_EffectivePeriod))
   JOIN dbo.WeeklyAvailabilities b WITH(UPDLOCK,HOLDLOCK,INDEX(IX_WeeklyAvailabilities_Instructor_EffectivePeriod))
     ON a.instructorId=b.instructorId AND a.availabilityId<b.availabilityId
    AND a.effectiveFromUtc<COALESCE(b.effectiveToUtc,@MaxUtc)
    AND b.effectiveFromUtc<COALESCE(a.effectiveToUtc,@MaxUtc)
   JOIN @I i ON i.instructorId=a.instructorId)
 BEGIN
   IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
   THROW 54020,''Availability versions overlap; half-open intervals must not overlap.'',1;
 END;
END;');

    EXEC(N'
CREATE TRIGGER dbo.TR_WeeklyAvailabilities_Immutable ON dbo.WeeklyAvailabilities
AFTER UPDATE AS
BEGIN
 SET NOCOUNT ON;
  /* The sole permitted version-row mutation is closing one current version.
     UTC end is exclusive; legacy end is the Cairo-local date of its final
     representable 100-nanosecond UTC instant. */
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.availabilityId=i.availabilityId
   WHERE NOT(d.isCurrent=1 AND d.effectiveToUtc IS NULL AND i.isCurrent=0 AND i.effectiveToUtc IS NOT NULL
     AND i.effectiveToUtc>i.effectiveFromUtc AND i.instructorId=d.instructorId
      AND i.submittedAt=d.submittedAt AND i.effectiveFromUtc=d.effectiveFromUtc
       AND i.effectiveFrom=d.effectiveFrom
       AND i.effectiveTo=CONVERT(date,(DATEADD(nanosecond,-100,i.effectiveToUtc) AT TIME ZONE ''UTC'') AT TIME ZONE ''Egypt Standard Time'')))
 BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54025,''Availability versions are immutable except for closing the current version.'',1; END;
END;');
    EXEC(N'
CREATE TRIGGER dbo.TR_WeeklyAvailabilities_NoDelete ON dbo.WeeklyAvailabilities
AFTER DELETE AS
BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM deleted)
 BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54026,''Availability version history cannot be deleted.'',1; END; END;');

    EXEC(N'
CREATE TRIGGER dbo.TR_AvailabilitySlots_Immutable ON dbo.AvailabilitySlots
AFTER UPDATE,DELETE AS
BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM inserted) OR EXISTS(SELECT 1 FROM deleted)
 BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54021,''Availability slots are append-only.'',1; END; END;');
    EXEC(N'
CREATE TRIGGER dbo.TR_ProposedAvailabilitySlots_Immutable ON dbo.ProposedAvailabilitySlots
AFTER UPDATE,DELETE AS
BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM inserted) OR EXISTS(SELECT 1 FROM deleted)
 BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54022,''Proposed availability slots are append-only.'',1; END; END;');
    EXEC(N'
CREATE TRIGGER dbo.TR_AvailabilityChangeRequests_SourceImmutable ON dbo.AvailabilityChangeRequests
AFTER INSERT,UPDATE AS
BEGIN SET NOCOUNT ON;
  /* Existing historical subtype rows may retain an unresolved NULL source.
     Every newly inserted subtype row must capture a source owned by its
     shared Requests instructor. */
  IF EXISTS(SELECT 1 FROM inserted i
            LEFT JOIN deleted d ON d.requestId=i.requestId
            LEFT JOIN dbo.Requests r ON r.requestId=i.requestId
            LEFT JOIN dbo.WeeklyAvailabilities wa
              ON wa.availabilityId=i.SourceAvailabilityId
             AND wa.instructorId=r.submittedByInstructorId
            WHERE d.requestId IS NULL
              AND (i.SourceAvailabilityId IS NULL OR wa.availabilityId IS NULL))
  BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54023,''New availability requests require a valid source version belonging to the submitting instructor.'',1; END;
  IF EXISTS(SELECT 1 FROM inserted i
            WHERE i.ResultAvailabilityId IS NOT NULL
              AND NOT EXISTS(SELECT 1 FROM deleted d WHERE d.requestId=i.requestId))
  BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54023,''ResultAvailabilityId must be NULL when the request is created.'',1; END;
  IF EXISTS(SELECT 1 FROM inserted i
            WHERE (i.WithdrawnByInstructorId IS NOT NULL OR i.WithdrawnAt IS NOT NULL)
              AND NOT EXISTS(SELECT 1 FROM deleted d WHERE d.requestId=i.requestId))
 BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54023,''Withdrawal metadata cannot be supplied when a request is created.'',1; END;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.requestId=i.requestId
           WHERE ISNULL(i.SourceAvailabilityId,-1)<>ISNULL(d.SourceAvailabilityId,-1)
              OR ISNULL(i.availabilityId,-1)<>ISNULL(d.availabilityId,-1)
              OR (d.ResultAvailabilityId IS NOT NULL AND ISNULL(i.ResultAvailabilityId,-1)<>d.ResultAvailabilityId)
              OR (d.WithdrawnByInstructorId IS NOT NULL AND ISNULL(i.WithdrawnByInstructorId,-1)<>d.WithdrawnByInstructorId)
              OR (d.WithdrawnAt IS NOT NULL AND ISNULL(i.WithdrawnAt,CONVERT(datetime2(7),''0001-01-01T00:00:00'',126))<>d.WithdrawnAt)
              OR (i.WithdrawnByInstructorId IS NULL AND i.WithdrawnAt IS NOT NULL)
              OR (i.WithdrawnByInstructorId IS NOT NULL AND i.WithdrawnAt IS NULL))
 BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54023,''Source/result and withdrawal evidence are immutable after their one-time assignment.'',1; END;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.requestId=i.requestId
           JOIN dbo.Requests r ON r.requestId=i.requestId
           WHERE d.WithdrawnByInstructorId IS NULL AND i.WithdrawnByInstructorId IS NOT NULL
             AND (r.status<>''Cancelled'' OR r.submittedByInstructorId<>i.WithdrawnByInstructorId))
 BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54023,''Withdrawal evidence requires a cancelled request and its submitting instructor.'',1; END;
END;');
    EXEC(N'
CREATE TRIGGER dbo.TR_AvailabilityRequestReconciliations_Immutable ON dbo.AvailabilityRequestReconciliations
AFTER UPDATE,DELETE AS
BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM inserted) OR EXISTS(SELECT 1 FROM deleted)
 BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54024,''Availability reconciliations are insert-only.'',1; END; END;');

    /* Table-valued slot input: zero rows is valid. Procedures validate each
       row and pairwise overlap before any write. */
    EXEC(N'CREATE TYPE dbo.AvailabilitySlotInput AS TABLE
      (dayOfWeek varchar(15) NOT NULL,startTime time(7) NOT NULL,endTime time(7) NOT NULL);');

    /* Procedure bodies follow in independent dynamic batches. Every procedure
       owns its transaction, sets XACT_ABORT ON, rejects ambient transactions,
       and releases applock automatically on commit/rollback. */
    EXEC(N'
CREATE PROCEDURE dbo.usp_WeeklyAvailability_SubmitInitial
 @ActorUserId int,@InstructorId int,@Slots dbo.AvailabilitySlotInput READONLY,@AvailabilityId int OUTPUT
AS
BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 THROW 54030,''Ambient transaction is unsupported.'',1;
 IF @ActorUserId IS NULL OR @InstructorId IS NULL OR @ActorUserId<>@InstructorId
   THROW 54031,''Initial availability actor must be the authenticated instructor.'',1;
 IF EXISTS(SELECT 1 FROM @Slots WHERE dayOfWeek NOT IN(''Saturday'',''Sunday'',''Monday'',''Tuesday'',''Wednesday'',''Thursday'') OR endTime<=startTime)
   THROW 54032,''Availability slot day or time is invalid.'',1;
 IF EXISTS(SELECT 1 FROM @Slots GROUP BY dayOfWeek,startTime HAVING COUNT(*)>1)
   THROW 54033,''Availability slots with the same day and start time overlap.'',1;
 IF EXISTS(SELECT 1 FROM @Slots a JOIN @Slots b ON a.dayOfWeek=b.dayOfWeek
           AND a.startTime<b.startTime
           AND a.startTime<b.endTime AND b.startTime<a.endTime)
   THROW 54034,''Availability slots overlap.'',1;
 SET @AvailabilityId=NULL;
 BEGIN TRY
  BEGIN TRANSACTION;
  DECLARE @resource nvarchar(255)=N''UniCal.Availability:''+CONVERT(nvarchar(20),@InstructorId),@lockResult int;
  EXEC @lockResult=sys.sp_getapplock @Resource=@resource,@LockMode=''Exclusive'',@LockOwner=''Transaction'',@LockTimeout=15000,@DbPrincipal=''public'';
  IF @lockResult<0 THROW 54035,''RETRYABLE: availability application lock unavailable.'',1;
  DECLARE @role varchar(20);
  SELECT @role=userType FROM dbo.Users WITH(UPDLOCK,HOLDLOCK) WHERE userId=@ActorUserId AND accountStatus=''Active'';
  IF @role IS NULL OR @role NOT IN(''Doctor'',''LabSupervisor'') THROW 54036,''Actor is not an active eligible instructor.'',1;
  IF EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities WITH(UPDLOCK,HOLDLOCK) WHERE instructorId=@InstructorId AND isCurrent=1)
    THROW 54037,''Initial availability already has a current version.'',1;
  IF EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities WITH(UPDLOCK,HOLDLOCK) WHERE instructorId=@InstructorId)
    THROW 54038,''Integrity exception: availability history exists without a current version; manual reconciliation required.'',1;
   DECLARE @now datetime2(7)=SYSUTCDATETIME();
   INSERT dbo.WeeklyAvailabilities
     (instructorId,submittedAt,effectiveFrom,effectiveTo,effectiveFromUtc,effectiveToUtc,isCurrent)
     VALUES(@InstructorId,@now,
       CONVERT(date,(@now AT TIME ZONE ''UTC'') AT TIME ZONE ''Egypt Standard Time''),
       NULL,@now,NULL,1);
  SET @AvailabilityId=CONVERT(int,SCOPE_IDENTITY());
  INSERT dbo.AvailabilitySlots(availabilityId,dayOfWeek,startTime,endTime)
    SELECT @AvailabilityId,dayOfWeek,startTime,endTime FROM @Slots;
  COMMIT TRANSACTION;
 END TRY BEGIN CATCH SET @AvailabilityId=NULL; IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW; END CATCH;
END;');
    EXEC(N'
CREATE TRIGGER dbo.TR_AvailabilityChangeRequests_NoDelete ON dbo.AvailabilityChangeRequests
AFTER DELETE AS
BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM deleted)
 BEGIN IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW 54027,''Availability request history cannot be deleted.'',1; END; END;');

    EXEC(N'
CREATE PROCEDURE dbo.usp_AvailabilityChangeRequest_Submit
 @ActorUserId int,@InstructorId int,@Reason nvarchar(max),@Slots dbo.AvailabilitySlotInput READONLY,@RequestId int OUTPUT
AS
BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 THROW 54040,''Ambient transaction is unsupported.'',1;
 IF @ActorUserId IS NULL OR @InstructorId IS NULL OR @ActorUserId<>@InstructorId
   THROW 54041,''Request actor must be its authenticated instructor.'',1;
 IF @Reason IS NOT NULL AND DATALENGTH(@Reason)>2000 THROW 54042,''Request reason exceeds NVARCHAR(1000).' ',1;
 IF EXISTS(SELECT 1 FROM @Slots WHERE dayOfWeek NOT IN(''Saturday'',''Sunday'',''Monday'',''Tuesday'',''Wednesday'',''Thursday'') OR endTime<=startTime)
   THROW 54043,''Proposed slot day or time is invalid.'',1;
 IF EXISTS(SELECT 1 FROM @Slots GROUP BY dayOfWeek,startTime HAVING COUNT(*)>1)
   THROW 54044,''Proposed slots with the same day and start time overlap.'',1;
 IF EXISTS(SELECT 1 FROM @Slots a JOIN @Slots b ON a.dayOfWeek=b.dayOfWeek
           AND a.startTime<b.startTime
           AND a.startTime<b.endTime AND b.startTime<a.endTime)
   THROW 54045,''Proposed slots overlap.'',1;
 SET @RequestId=NULL;
 BEGIN TRY
  BEGIN TRANSACTION;
  DECLARE @resource nvarchar(255)=N''UniCal.Availability:''+CONVERT(nvarchar(20),@InstructorId),@lockResult int;
  EXEC @lockResult=sys.sp_getapplock @Resource=@resource,@LockMode=''Exclusive'',@LockOwner=''Transaction'',@LockTimeout=15000,@DbPrincipal=''public'';
  IF @lockResult<0 THROW 54046,''RETRYABLE: availability application lock unavailable.'',1;
  DECLARE @role varchar(20),@source int;
  SELECT @role=userType FROM dbo.Users WITH(UPDLOCK,HOLDLOCK) WHERE userId=@ActorUserId AND accountStatus=''Active'';
  IF @role IS NULL OR @role NOT IN(''Doctor'',''LabSupervisor'') THROW 54047,''Actor is not an active eligible instructor.'',1;
  SELECT @source=availabilityId FROM dbo.WeeklyAvailabilities WITH(UPDLOCK,HOLDLOCK)
    WHERE instructorId=@InstructorId AND isCurrent=1 AND effectiveToUtc IS NULL;
  IF @source IS NULL THROW 54048,''No valid current availability version exists.'',1;
  DECLARE @now datetime2(7)=SYSUTCDATETIME();
  INSERT dbo.Requests(submittedByInstructorId,submittedAt,status,reason)
    VALUES(@InstructorId,@now,''Pending'',CONVERT(nvarchar(1000),@Reason));
  SET @RequestId=CONVERT(int,SCOPE_IDENTITY());
  INSERT dbo.AvailabilityChangeRequests(requestId,SourceAvailabilityId,ResultAvailabilityId)
    VALUES(@RequestId,@source,NULL);
  INSERT dbo.ProposedAvailabilitySlots(requestId,dayOfWeek,startTime,endTime)
    SELECT @RequestId,dayOfWeek,startTime,endTime FROM @Slots;
  COMMIT TRANSACTION;
 END TRY BEGIN CATCH SET @RequestId=NULL; IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW; END CATCH;
END;');

    EXEC(N'
CREATE PROCEDURE dbo.usp_AvailabilityChangeRequest_Approve
 @RequestId int,@AdminActorId int,@DecisionNotes nvarchar(500)=NULL
AS
BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 THROW 54050,''Ambient transaction is unsupported.'',1;
 IF @RequestId IS NULL OR @AdminActorId IS NULL THROW 54051,''Request and Admin identifiers are required.'',1;
 /* Preliminary unlocked owner lookup; this result only identifies lock key. */
 DECLARE @instructorId int;
 SELECT @instructorId=r.submittedByInstructorId FROM dbo.Requests r
 JOIN dbo.AvailabilityChangeRequests acr ON acr.requestId=r.requestId WHERE r.requestId=@RequestId;
 IF @instructorId IS NULL THROW 54052,''Availability request was not found.'',1;
 BEGIN TRY
  BEGIN TRANSACTION;
  DECLARE @resource nvarchar(255)=N''UniCal.Availability:''+CONVERT(nvarchar(20),@instructorId),@lockResult int;
  EXEC @lockResult=sys.sp_getapplock @Resource=@resource,@LockMode=''Exclusive'',@LockOwner=''Transaction'',@LockTimeout=15000,@DbPrincipal=''public'';
  IF @lockResult<0 THROW 54053,''RETRYABLE: availability application lock unavailable.'',1;
  DECLARE @lockedInstructor int,@status varchar(20),@sourceId int,@resultId int,@currentId int,@role varchar(20),@now datetime2(7);
  SELECT @lockedInstructor=submittedByInstructorId,@status=status FROM dbo.Requests WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId;
  SELECT @sourceId=SourceAvailabilityId,@resultId=ResultAvailabilityId FROM dbo.AvailabilityChangeRequests WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId;
  IF @lockedInstructor IS NULL OR @lockedInstructor<>@instructorId THROW 54054,''Request owner changed after lock-key lookup.'',1;
  IF @status<>''Pending'' THROW 54055,''Request is no longer Pending.'',1;
  IF @sourceId IS NULL OR @resultId IS NOT NULL THROW 54057,''Request source/result references are invalid.'',1;
  IF NOT EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities WITH(UPDLOCK,HOLDLOCK)
                WHERE availabilityId=@sourceId AND instructorId=@instructorId)
    THROW 54060,''Source version does not belong to request instructor.'',1;
  SELECT @currentId=availabilityId FROM dbo.WeeklyAvailabilities WITH(UPDLOCK,HOLDLOCK)
    WHERE instructorId=@instructorId AND isCurrent=1 AND effectiveToUtc IS NULL;
  IF @currentId IS NULL OR @currentId<>@sourceId
    THROW 54059,''STALE: source availability is no longer current; no writes made.'',1;
  IF EXISTS(SELECT 1 FROM dbo.AvailabilityRequestReconciliations WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId)
    THROW 54056,''Reconciled request is not actionable.'',1;
  SELECT @role=userType FROM dbo.Users WITH(UPDLOCK,HOLDLOCK) WHERE userId=@AdminActorId AND accountStatus=''Active'';
  IF @role IS NULL OR @role<>''Admin'' THROW 54058,''Actor is not an active Admin.'',1;
  IF EXISTS(SELECT 1 FROM dbo.ProposedAvailabilitySlots WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId
            AND (dayOfWeek NOT IN(''Saturday'',''Sunday'',''Monday'',''Tuesday'',''Wednesday'',''Thursday'') OR endTime<=startTime))
    THROW 54061,''Proposed slot set is invalid.'',1;
  IF EXISTS(SELECT 1 FROM dbo.ProposedAvailabilitySlots a WITH(UPDLOCK,HOLDLOCK) JOIN dbo.ProposedAvailabilitySlots b WITH(UPDLOCK,HOLDLOCK)
            ON a.requestId=b.requestId AND a.dayOfWeek=b.dayOfWeek AND a.proposedSlotId<b.proposedSlotId
           AND a.startTime<b.endTime AND b.startTime<a.endTime WHERE a.requestId=@RequestId)
    THROW 54062,''Proposed slot set overlaps.'',1;
  IF (SELECT COUNT(*) FROM dbo.WeeklyAvailabilities WHERE instructorId=@instructorId AND isCurrent=1)<>1
    THROW 54063,''Instructor current-version invariant is corrupt.'',1;
   SET @now=SYSUTCDATETIME();
   UPDATE dbo.WeeklyAvailabilities
      SET isCurrent=0,effectiveToUtc=@now,
          effectiveTo=CONVERT(date,(DATEADD(nanosecond,-100,@now) AT TIME ZONE ''UTC'') AT TIME ZONE ''Egypt Standard Time'')
   WHERE availabilityId=@sourceId AND instructorId=@instructorId AND isCurrent=1 AND effectiveToUtc IS NULL;
  IF @@ROWCOUNT<>1 THROW 54064,''Current source changed during approval.'',1;
   INSERT dbo.WeeklyAvailabilities
     (instructorId,submittedAt,effectiveFrom,effectiveTo,effectiveFromUtc,effectiveToUtc,isCurrent)
     VALUES(@instructorId,@now,
       CONVERT(date,(@now AT TIME ZONE ''UTC'') AT TIME ZONE ''Egypt Standard Time''),
       NULL,@now,NULL,1);
  SET @currentId=CONVERT(int,SCOPE_IDENTITY());
  INSERT dbo.AvailabilitySlots(availabilityId,dayOfWeek,startTime,endTime)
    SELECT @currentId,dayOfWeek,startTime,endTime FROM dbo.ProposedAvailabilitySlots WHERE requestId=@RequestId;
  UPDATE dbo.AvailabilityChangeRequests SET ResultAvailabilityId=@currentId
    WHERE requestId=@RequestId AND SourceAvailabilityId=@sourceId AND ResultAvailabilityId IS NULL;
  IF @@ROWCOUNT<>1 THROW 54065,''Could not link approved result version.'',1;
  UPDATE dbo.Requests SET status=''Approved'',reviewedByAdminId=@AdminActorId,reviewedAt=@now,decisionNotes=@DecisionNotes
    WHERE requestId=@RequestId AND status=''Pending'';
  IF @@ROWCOUNT<>1 THROW 54066,''Request decision changed during approval.'',1;
  IF (SELECT COUNT(*) FROM dbo.WeeklyAvailabilities WHERE instructorId=@instructorId AND isCurrent=1)<>1
    THROW 54067,''Approval did not leave exactly one current version.'',1;
  COMMIT TRANSACTION;
 END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW; END CATCH;
END;');

    EXEC(N'
CREATE PROCEDURE dbo.usp_AvailabilityChangeRequest_Reject
 @RequestId int,@AdminActorId int,@DecisionNotes nvarchar(500)=NULL
AS
BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 THROW 54070,''Ambient transaction is unsupported.'',1;
 DECLARE @instructorId int;
 SELECT @instructorId=r.submittedByInstructorId FROM dbo.Requests r
 JOIN dbo.AvailabilityChangeRequests acr ON acr.requestId=r.requestId WHERE r.requestId=@RequestId;
 IF @instructorId IS NULL THROW 54071,''Availability request was not found.'',1;
 BEGIN TRY
  BEGIN TRANSACTION;
  DECLARE @resource nvarchar(255)=N''UniCal.Availability:''+CONVERT(nvarchar(20),@instructorId),@lockResult int;
  EXEC @lockResult=sys.sp_getapplock @Resource=@resource,@LockMode=''Exclusive'',@LockOwner=''Transaction'',@LockTimeout=15000,@DbPrincipal=''public'';
  IF @lockResult<0 THROW 54072,''RETRYABLE: availability application lock unavailable.'',1;
  DECLARE @owner int,@status varchar(20),@sourceId int,@resultId int,@currentId int,@role varchar(20),@now datetime2(7);
  SELECT @owner=submittedByInstructorId,@status=status FROM dbo.Requests WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId;
  SELECT @sourceId=SourceAvailabilityId,@resultId=ResultAvailabilityId FROM dbo.AvailabilityChangeRequests WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId;
  IF @owner IS NULL OR @owner<>@instructorId THROW 54073,''Request owner changed after lock-key lookup.'',1;
  IF @status<>''Pending'' THROW 54074,''Request is no longer Pending.'',1;
  IF @sourceId IS NULL OR @resultId IS NOT NULL OR NOT EXISTS(
      SELECT 1 FROM dbo.WeeklyAvailabilities WITH(UPDLOCK,HOLDLOCK)
       WHERE availabilityId=@sourceId AND instructorId=@instructorId)
    THROW 54077,''Invalid source reference; normal rejection made no writes.'',1;
  SELECT @currentId=availabilityId FROM dbo.WeeklyAvailabilities WITH(UPDLOCK,HOLDLOCK)
   WHERE instructorId=@instructorId AND isCurrent=1 AND effectiveToUtc IS NULL;
  IF @sourceId IS NULL OR @sourceId<>@currentId OR @resultId IS NOT NULL
    THROW 54077,''STALE or invalid source: normal rejection made no writes.'',1;
  IF EXISTS(SELECT 1 FROM dbo.AvailabilityRequestReconciliations WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId)
    THROW 54075,''Reconciled request is not actionable.'',1;
  SELECT @role=userType FROM dbo.Users WITH(UPDLOCK,HOLDLOCK) WHERE userId=@AdminActorId AND accountStatus=''Active'';
  IF @role IS NULL OR @role<>''Admin'' THROW 54076,''Actor is not an active Admin.'',1;
  SET @now=SYSUTCDATETIME();
  UPDATE dbo.Requests SET status=''Rejected'',reviewedByAdminId=@AdminActorId,reviewedAt=@now,decisionNotes=@DecisionNotes
   WHERE requestId=@RequestId AND status=''Pending'';
  IF @@ROWCOUNT<>1 THROW 54078,''Request decision changed during rejection.'',1;
  COMMIT TRANSACTION;
 END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW; END CATCH;
END;');

    EXEC(N'
CREATE PROCEDURE dbo.usp_AvailabilityChangeRequest_Withdraw @RequestId int,@ActorUserId int
AS
BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 THROW 54080,''Ambient transaction is unsupported.'',1;
 DECLARE @instructorId int;
 SELECT @instructorId=r.submittedByInstructorId FROM dbo.Requests r
 JOIN dbo.AvailabilityChangeRequests acr ON acr.requestId=r.requestId WHERE r.requestId=@RequestId;
 IF @instructorId IS NULL THROW 54081,''Availability request was not found.'',1;
 IF @ActorUserId<>@instructorId THROW 54082,''Only the submitting instructor may withdraw this request.'',1;
 BEGIN TRY
  BEGIN TRANSACTION;
  DECLARE @resource nvarchar(255)=N''UniCal.Availability:''+CONVERT(nvarchar(20),@instructorId),@lockResult int;
  EXEC @lockResult=sys.sp_getapplock @Resource=@resource,@LockMode=''Exclusive'',@LockOwner=''Transaction'',@LockTimeout=15000,@DbPrincipal=''public'';
  IF @lockResult<0 THROW 54083,''RETRYABLE: availability application lock unavailable.'',1;
  DECLARE @owner int,@status varchar(20),@role varchar(20);
  SELECT @owner=submittedByInstructorId,@status=status FROM dbo.Requests WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId;
  IF NOT EXISTS(SELECT 1 FROM dbo.AvailabilityChangeRequests WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId)
    THROW 54084,''Availability request subtype changed or disappeared.'',1;
  SELECT @role=userType FROM dbo.Users WITH(UPDLOCK,HOLDLOCK) WHERE userId=@ActorUserId AND accountStatus=''Active'';
  IF @owner IS NULL OR @owner<>@instructorId OR @owner<>@ActorUserId THROW 54084,''Request ownership changed or actor is not owner.'',1;
  IF @role IS NULL OR @role NOT IN(''Doctor'',''LabSupervisor'') THROW 54085,''Actor is not an eligible instructor.'',1;
  IF @status<>''Pending'' OR EXISTS(SELECT 1 FROM dbo.AvailabilityRequestReconciliations WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId)
    THROW 54086,''Only unreconciled Pending requests may be withdrawn.'',1;
   /* Use subtype-specific withdrawal evidence. Shared Admin review fields and
      decisionNotes are deliberately left unchanged. M3 must approve the shared
      Requests write path/permissions and confirm TR_Requests_ValidateRoles
      permits this instructor Cancelled transition without Admin review fields. */
  DECLARE @withdrawnAt datetime2(7)=SYSUTCDATETIME();
   UPDATE dbo.Requests SET status=''Cancelled''
   WHERE requestId=@RequestId AND status=''Pending'';
  IF @@ROWCOUNT<>1 THROW 54087,''Request changed during withdrawal.'',1;
   UPDATE dbo.AvailabilityChangeRequests
      SET WithdrawnByInstructorId=@ActorUserId,WithdrawnAt=@withdrawnAt
    WHERE requestId=@RequestId AND WithdrawnByInstructorId IS NULL AND WithdrawnAt IS NULL;
   IF @@ROWCOUNT<>1 THROW 54088,''Withdrawal metadata could not be recorded exactly once.'',1;
  COMMIT TRANSACTION;
 END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW; END CATCH;
END;');

    EXEC(N'
CREATE PROCEDURE dbo.usp_AvailabilityChangeRequest_ReconcileStale
 @RequestId int,@AdminActorId int,@Reason nvarchar(max)
AS
BEGIN
 SET NOCOUNT ON; SET XACT_ABORT ON;
 IF @@TRANCOUNT<>0 THROW 54090,''Ambient transaction is unsupported.'',1;
 IF @Reason IS NULL OR DATALENGTH(@Reason)>2000 OR LEN(LTRIM(RTRIM(@Reason)))=0
   THROW 54091,''A non-empty reconciliation reason up to NVARCHAR(1000) is required.'',1;
 DECLARE @instructorId int;
 SELECT @instructorId=r.submittedByInstructorId FROM dbo.Requests r
 JOIN dbo.AvailabilityChangeRequests acr ON acr.requestId=r.requestId WHERE r.requestId=@RequestId;
 IF @instructorId IS NULL THROW 54092,''Availability request was not found.'',1;
 BEGIN TRY
  BEGIN TRANSACTION;
  DECLARE @resource nvarchar(255)=N''UniCal.Availability:''+CONVERT(nvarchar(20),@instructorId),@lockResult int;
  EXEC @lockResult=sys.sp_getapplock @Resource=@resource,@LockMode=''Exclusive'',@LockOwner=''Transaction'',@LockTimeout=15000,@DbPrincipal=''public'';
  IF @lockResult<0 THROW 54093,''RETRYABLE: availability application lock unavailable.'',1;
  DECLARE @owner int,@status varchar(20),@sourceId int,@resultId int,@currentId int,@role varchar(20),@now datetime2(7);
  SELECT @owner=submittedByInstructorId,@status=status FROM dbo.Requests WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId;
  SELECT @sourceId=SourceAvailabilityId,@resultId=ResultAvailabilityId FROM dbo.AvailabilityChangeRequests WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId;
  IF @owner IS NULL OR @owner<>@instructorId THROW 54094,''Request owner changed after lock-key lookup.'',1;
  IF @status<>''Pending'' THROW 54095,''Only Pending requests may be reconciled.'',1;
  IF @sourceId IS NULL OR @resultId IS NOT NULL OR NOT EXISTS(SELECT 1 FROM dbo.WeeklyAvailabilities WITH(UPDLOCK,HOLDLOCK)
                                     WHERE availabilityId=@sourceId AND instructorId=@instructorId)
    THROW 54098,''Original source is missing or does not belong to instructor.'',1;
  SELECT @currentId=availabilityId FROM dbo.WeeklyAvailabilities WITH(UPDLOCK,HOLDLOCK)
   WHERE instructorId=@instructorId AND isCurrent=1 AND effectiveToUtc IS NULL;
  IF @currentId=@sourceId THROW 54099,''Source is still current; request is not stale.'',1;
  IF EXISTS(SELECT 1 FROM dbo.AvailabilityRequestReconciliations WITH(UPDLOCK,HOLDLOCK) WHERE requestId=@RequestId)
    THROW 54097,''Request already has a reconciliation record.'',1;
  SELECT @role=userType FROM dbo.Users WITH(UPDLOCK,HOLDLOCK) WHERE userId=@AdminActorId AND accountStatus=''Active'';
  IF @role IS NULL OR @role<>''Admin'' THROW 54096,''Actor is not an active Admin.'',1;
  SET @now=SYSUTCDATETIME();
  INSERT dbo.AvailabilityRequestReconciliations
   (requestId,reconciliationType,reconciledByAdminId,reconciledAt,reason,sourceAvailabilityIdAtReconciliation,currentAvailabilityIdAtReconciliation)
   VALUES(@RequestId,''StaleSource'',@AdminActorId,@now,CONVERT(nvarchar(1000),@Reason),@sourceId,@currentId);
  COMMIT TRANSACTION;
 END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK TRANSACTION; THROW; END CATCH;
END;');

    /* Queue/history contracts: reconciled rows stay Pending but are omitted
       from actionable results and exposed as Stale/Reconciled in history. */
    EXEC(N'CREATE VIEW dbo.vw_AdminActionableAvailabilityChangeRequests AS
      SELECT r.requestId,r.submittedByInstructorId,r.submittedAt,r.reason,acr.SourceAvailabilityId
      FROM dbo.Requests r JOIN dbo.AvailabilityChangeRequests acr ON acr.requestId=r.requestId
      WHERE r.status=''Pending'' AND acr.SourceAvailabilityId IS NOT NULL AND NOT EXISTS
        (SELECT 1 FROM dbo.AvailabilityRequestReconciliations x WHERE x.requestId=r.requestId);');
    EXEC(N'CREATE VIEW dbo.vw_AvailabilityChangeRequestHistory AS
      SELECT r.requestId,r.submittedByInstructorId,r.submittedAt,r.status,acr.SourceAvailabilityId,acr.ResultAvailabilityId,
             CASE WHEN x.requestId IS NOT NULL THEN ''Stale/Reconciled''
                  WHEN acr.SourceAvailabilityId IS NULL THEN ''Legacy/SourceUnresolved''
                  ELSE r.status END AS availabilityHistoryState,
             x.reconciledByAdminId,x.reconciledAt,x.reason AS reconciliationReason,
              x.sourceAvailabilityIdAtReconciliation,x.currentAvailabilityIdAtReconciliation,
              acr.WithdrawnByInstructorId,acr.WithdrawnAt
      FROM dbo.Requests r JOIN dbo.AvailabilityChangeRequests acr ON acr.requestId=r.requestId
      LEFT JOIN dbo.AvailabilityRequestReconciliations x ON x.requestId=r.requestId;');

    /* Scheduling boundary (not implemented here): a future validator must use
       persisted OccurrenceStartUtc/OccurrenceEndUtc half-open intervals and
       require the complete 120-elapsed-minute Session interval to fit inside
       one applicable availability version. It must also cover every instant
       using the campus-local weekly slot pattern; it must not cross a version
       boundary. OccurrenceDate/StartTime remain local recurrence/display data.
       The approved occurrence UTC migration and consistent Africa/Cairo
       writers must precede that validator. M2 never updates existing Sessions
       or SessionOccurrences. */

     /* This conditional review stop is distinct from migration logic. The
        default remains closed. Separately authorized preparation must resolve
        all preceding inventory/data/M3 gates and deliberately set the approval
        flag; this file itself is not executable or deployment-ready. */
     IF @migrationExecutionApproved<>1
       THROW 54100, 'REVIEW-ONLY STOP: migration execution has not been separately authorized.', 1;

     /* App roles, recursive memberships, effective direct/inherited permissions,
        actor-ID authentication/binding, ownership chaining, M3 shared-Requests
        interfaces, and procedure execution must be verified live. Normal app
        principals must use controlled procedures rather than direct writes to availability versions/slots,
        requests, or migration evidence. Specifically, they must lack
        ALTER/DROP/TRUNCATE rights on dbo.AvailabilityBoundaryMigrationEvidence
        and must not alter/disable its immutability trigger. Any privileged
        maintenance path must be explicitly controlled and audited. These are
        M3/deployment permission decisions; no GRANT, DENY, membership, signing,
        or EXECUTE AS mechanism is guessed here. */

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO

/* No AuditLogs writes are assumed; audit field conventions need a reviewed
   integration contract. Occurrence tables/triggers are not modified here. */
