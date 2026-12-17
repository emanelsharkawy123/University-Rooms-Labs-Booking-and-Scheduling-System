/*
  UniCalDB Migration 004 rollback — REVIEW DRAFT ONLY. DO NOT EXECUTE.

  This draft is deliberately non-destructive. It preserves every availability
  version/slot, request, source/result reference, withdrawal evidence, and
  reconciliation and AvailabilityBoundaryMigrationEvidence record. Legacy
  effectiveFrom/effectiveTo DATE columns remain under their original names and
  retain their Cairo-local compatibility projections; the added
  effectiveFromUtc/effectiveToUtc columns are retained as well. It does not drop
  procedures, triggers, views, types, columns, indexes, or constraints. It does
  not reverse UTC mappings or restore prior DATE values. Once M2 procedures have been used, schema rollback
  could destroy operational or audit evidence and is unsafe; prefer disabling
  application use and applying a forward repair.

  Safe operator action (outside SQL): disable M2 application entry points after
  coordinating service state, while retaining database objects and all rows.
  This file is only an inventory/precondition checklist and intentionally ends
  in a fail-closed stop; it is not an executable rollback.
*/
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
GO

DECLARE @expectedWeeklyOverlapTriggerHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedSourceImmutableTriggerHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedReconciliationImmutableTriggerHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedInitialProcedureHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedSubmitProcedureHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedApproveProcedureHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedRejectProcedureHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedWithdrawProcedureHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedReconcileProcedureHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedWeeklyImmutableTriggerHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedWeeklyNoDeleteTriggerHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedAvailabilitySlotsImmutableTriggerHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedProposedSlotsImmutableTriggerHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedRequestNoDeleteTriggerHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedAdminQueueViewHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedRequestHistoryViewHash varbinary(32)=NULL; -- REQUIRED live reviewed definition
DECLARE @expectedBoundaryEvidenceImmutableTriggerHash varbinary(32)=NULL; -- REQUIRED live reviewed definition

IF @expectedWeeklyOverlapTriggerHash IS NULL OR @expectedSourceImmutableTriggerHash IS NULL
 OR @expectedReconciliationImmutableTriggerHash IS NULL OR @expectedInitialProcedureHash IS NULL
 OR @expectedSubmitProcedureHash IS NULL OR @expectedApproveProcedureHash IS NULL
 OR @expectedRejectProcedureHash IS NULL OR @expectedWithdrawProcedureHash IS NULL
 OR @expectedReconcileProcedureHash IS NULL OR @expectedWeeklyImmutableTriggerHash IS NULL
 OR @expectedWeeklyNoDeleteTriggerHash IS NULL OR @expectedAvailabilitySlotsImmutableTriggerHash IS NULL
 OR @expectedProposedSlotsImmutableTriggerHash IS NULL OR @expectedRequestNoDeleteTriggerHash IS NULL
 OR @expectedAdminQueueViewHash IS NULL OR @expectedRequestHistoryViewHash IS NULL
 OR @expectedBoundaryEvidenceImmutableTriggerHash IS NULL
    THROW 54901, 'FAIL-CLOSED: obtain and review deployed M2 object definitions before considering rollback.', 1;

IF OBJECT_ID(N'dbo.WeeklyAvailabilities',N'U') IS NULL
 OR OBJECT_ID(N'dbo.AvailabilitySlots',N'U') IS NULL
 OR OBJECT_ID(N'dbo.AvailabilityChangeRequests',N'U') IS NULL
 OR OBJECT_ID(N'dbo.ProposedAvailabilitySlots',N'U') IS NULL
 OR OBJECT_ID(N'dbo.AvailabilityRequestReconciliations',N'U') IS NULL
 OR OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence',N'U') IS NULL
    THROW 54902, 'M2 object inventory is incomplete; stop and inspect deployed state.', 1;
IF NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities') AND name=N'effectiveFromUtc')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities') AND name=N'effectiveToUtc')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests') AND name=N'WithdrawnByInstructorId')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests') AND name=N'WithdrawnAt')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests') AND name=N'SourceAvailabilityId')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests') AND name=N'ResultAvailabilityId')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations') AND name=N'reconciliationType')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations') AND name=N'reconciledByAdminId')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations') AND name=N'reconciledAt')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations') AND name=N'reason')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations') AND name=N'sourceAvailabilityIdAtReconciliation')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations') AND name=N'currentAvailabilityIdAtReconciliation')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence') AND name=N'availabilityId')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence') AND name=N'approvedEffectiveFromUtc')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence') AND name=N'approvedEffectiveToUtc')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence') AND name=N'mappingEvidence')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence') AND name=N'reviewedByAdminId')
 OR NOT EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence') AND name=N'reviewedAtUtc')
 OR NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests')
                AND name=N'CK_AvailabilityChangeRequests_WithdrawalPair')
 OR NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests')
                AND name=N'CK_AvailabilityChangeRequests_SourceResultDifferent')
 OR NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence')
                AND name=N'CK_AvailabilityBoundaryMigrationEvidence_Evidence')
 OR NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence')
                AND name=N'CK_AvailabilityBoundaryMigrationEvidence_Period')
 OR NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations')
                AND name=N'CK_AvailabilityRequestReconciliations_Type')
 OR NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations')
                AND name=N'CK_AvailabilityRequestReconciliations_Reason')
 OR NOT EXISTS(SELECT 1 FROM sys.key_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence')
                AND name=N'PK_AvailabilityBoundaryMigrationEvidence' AND type=N'PK')
 OR NOT EXISTS(SELECT 1 FROM sys.key_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations')
                AND name=N'PK_AvailabilityRequestReconciliations' AND type=N'PK')
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence')
                AND name=N'FK_AvailabilityBoundaryMigrationEvidence_Availability')
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityBoundaryMigrationEvidence')
                AND name=N'FK_AvailabilityBoundaryMigrationEvidence_Reviewer')
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests')
                AND name=N'FK_AvailabilityChangeRequests_SourceAvailability')
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests')
                AND name=N'FK_AvailabilityChangeRequests_ResultAvailability')
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests')
                AND name=N'FK_AvailabilityChangeRequests_WithdrawnByInstructor')
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests')
                AND name=N'FK_AvailabilityChangeRequests_Requests')
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations')
                AND name=N'FK_AvailabilityRequestReconciliations_Request')
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations')
                AND name=N'FK_AvailabilityRequestReconciliations_Admin')
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations')
                AND name=N'FK_AvailabilityRequestReconciliations_Source')
 OR NOT EXISTS(SELECT 1 FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.AvailabilityRequestReconciliations')
                AND name=N'FK_AvailabilityRequestReconciliations_Current')
 OR NOT EXISTS(SELECT 1 FROM sys.triggers WHERE object_id=OBJECT_ID(N'dbo.TR_AvailabilityBoundaryMigrationEvidence_Immutable',N'TR')
                AND is_disabled=0 AND is_instead_of_trigger=0)
 OR NOT EXISTS(SELECT 1 FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities')
                AND name=N'CK_WeeklyAvailabilities_VersionState')
 OR NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities')
                AND name=N'IX_WeeklyAvailabilities_Instructor_EffectivePeriod')
 OR NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.AvailabilitySlots')
                AND name=N'UX_AvailabilitySlots_Version_Day_Start')
 OR NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.ProposedAvailabilitySlots')
                AND name=N'UX_ProposedAvailabilitySlots_Request_Day_Start')
 OR TYPE_ID(N'dbo.AvailabilitySlotInput') IS NULL
     THROW 54902, 'M2 schema inventory is incomplete; inspect deployed state.', 1;

/* Capture definitions for identity comparison only. Never calculate expected
   hashes from the source creation script or assume it matches deployment. */
DECLARE @weeklyTrigger nvarchar(max),@sourceTrigger nvarchar(max),@reconTrigger nvarchar(max);
DECLARE @initialProc nvarchar(max),@submitProc nvarchar(max),@approveProc nvarchar(max);
DECLARE @rejectProc nvarchar(max),@withdrawProc nvarchar(max),@reconcileProc nvarchar(max);
DECLARE @weeklyImmutable nvarchar(max),@weeklyNoDelete nvarchar(max),@slotsImmutable nvarchar(max);
DECLARE @proposedImmutable nvarchar(max),@requestNoDelete nvarchar(max),@adminQueueView nvarchar(max),@historyView nvarchar(max);
DECLARE @boundaryEvidenceImmutable nvarchar(max);
SELECT @weeklyTrigger=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.TR_WeeklyAvailabilities_PreventOverlap',N'TR');
SELECT @sourceTrigger=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.TR_AvailabilityChangeRequests_SourceImmutable',N'TR');
SELECT @reconTrigger=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.TR_AvailabilityRequestReconciliations_Immutable',N'TR');
SELECT @initialProc=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.usp_WeeklyAvailability_SubmitInitial',N'P');
SELECT @submitProc=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.usp_AvailabilityChangeRequest_Submit',N'P');
SELECT @approveProc=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.usp_AvailabilityChangeRequest_Approve',N'P');
SELECT @rejectProc=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.usp_AvailabilityChangeRequest_Reject',N'P');
SELECT @withdrawProc=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.usp_AvailabilityChangeRequest_Withdraw',N'P');
SELECT @reconcileProc=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.usp_AvailabilityChangeRequest_ReconcileStale',N'P');
SELECT @weeklyImmutable=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.TR_WeeklyAvailabilities_Immutable',N'TR');
SELECT @weeklyNoDelete=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.TR_WeeklyAvailabilities_NoDelete',N'TR');
SELECT @slotsImmutable=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.TR_AvailabilitySlots_Immutable',N'TR');
SELECT @proposedImmutable=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.TR_ProposedAvailabilitySlots_Immutable',N'TR');
SELECT @requestNoDelete=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.TR_AvailabilityChangeRequests_NoDelete',N'TR');
SELECT @adminQueueView=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.vw_AdminActionableAvailabilityChangeRequests',N'V');
SELECT @historyView=definition FROM sys.sql_modules WHERE object_id=OBJECT_ID(N'dbo.vw_AvailabilityChangeRequestHistory',N'V');
SELECT @boundaryEvidenceImmutable=definition FROM sys.sql_modules
 WHERE object_id=OBJECT_ID(N'dbo.TR_AvailabilityBoundaryMigrationEvidence_Immutable',N'TR');
IF @weeklyTrigger IS NULL OR @sourceTrigger IS NULL OR @reconTrigger IS NULL
 OR @initialProc IS NULL OR @submitProc IS NULL OR @approveProc IS NULL
 OR @rejectProc IS NULL OR @withdrawProc IS NULL OR @reconcileProc IS NULL
 OR @weeklyImmutable IS NULL OR @weeklyNoDelete IS NULL OR @slotsImmutable IS NULL
 OR @proposedImmutable IS NULL OR @requestNoDelete IS NULL OR @adminQueueView IS NULL OR @historyView IS NULL
 OR @boundaryEvidenceImmutable IS NULL
    THROW 54903, 'An M2 definition is absent or unavailable; do not infer migration state.', 1;
IF HASHBYTES('SHA2_256',CONVERT(varbinary(max),@weeklyTrigger))<>@expectedWeeklyOverlapTriggerHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@sourceTrigger))<>@expectedSourceImmutableTriggerHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@reconTrigger))<>@expectedReconciliationImmutableTriggerHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@initialProc))<>@expectedInitialProcedureHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@submitProc))<>@expectedSubmitProcedureHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@approveProc))<>@expectedApproveProcedureHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@rejectProc))<>@expectedRejectProcedureHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@withdrawProc))<>@expectedWithdrawProcedureHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@reconcileProc))<>@expectedReconcileProcedureHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@weeklyImmutable))<>@expectedWeeklyImmutableTriggerHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@weeklyNoDelete))<>@expectedWeeklyNoDeleteTriggerHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@slotsImmutable))<>@expectedAvailabilitySlotsImmutableTriggerHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@proposedImmutable))<>@expectedProposedSlotsImmutableTriggerHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@requestNoDelete))<>@expectedRequestNoDeleteTriggerHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@adminQueueView))<>@expectedAdminQueueViewHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@historyView))<>@expectedRequestHistoryViewHash
 OR HASHBYTES('SHA2_256',CONVERT(varbinary(max),@boundaryEvidenceImmutable))<>@expectedBoundaryEvidenceImmutableTriggerHash
    THROW 54904, 'Deployed M2 definitions differ from the separately reviewed rollback baseline.', 1;

/* The following are read-only indicators, not proof that rollback is safe.
   Any row written/changed through M2 requires forward repair or a separately
   approved data-preserving plan. The review draft never deletes these rows. */
IF EXISTS(SELECT 1 FROM dbo.AvailabilityRequestReconciliations)
    PRINT 'M2 reconciliation evidence exists; retain it and do not roll back schema.';
IF EXISTS(SELECT 1 FROM dbo.AvailabilityBoundaryMigrationEvidence)
    PRINT 'Durable legacy boundary mapping evidence exists; preserve it and do not roll back schema.';
IF EXISTS(SELECT 1 FROM dbo.AvailabilityChangeRequests
          WHERE SourceAvailabilityId IS NOT NULL OR ResultAvailabilityId IS NOT NULL)
    PRINT 'M2 source/result references exist; retain them and do not roll back schema.';
IF EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.WeeklyAvailabilities')
          AND name IN(N'effectiveFromUtc',N'effectiveToUtc'))
    PRINT 'UTC boundary columns coexist with unchanged DATE evidence; do not discard or reverse mappings.';
IF EXISTS(SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.AvailabilityChangeRequests')
          AND name IN(N'WithdrawnByInstructorId',N'WithdrawnAt'))
    PRINT 'Withdrawal actor/time evidence exists; preserve it and do not remove these columns.';

THROW 54905, 'FAIL-CLOSED: no destructive M2 rollback is authorized. Disable application use and repair forward while preserving all data.', 1;
GO
