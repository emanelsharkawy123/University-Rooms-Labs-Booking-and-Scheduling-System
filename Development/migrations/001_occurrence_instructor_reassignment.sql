/*
  UniCalDB migration draft: permit an occurrence instructor who has a matching,
  approved Teaching Assignment for the same course, level, semester, type, and
  student group.

  Review only. Do not run until approved. This changes only
  dbo.TR_OccurrenceInstructorAssignments_Validate. It deliberately aborts until
  a reviewer records the SHA-256 of the verified live pre-migration definition
  and its module SET options below. Never populate these from the creation
  script by assumption.
*/
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
DECLARE @targetObjectId int = OBJECT_ID(N'dbo.TR_OccurrenceInstructorAssignments_Validate', N'TR');
DECLARE @oldDefinition nvarchar(max);
DECLARE @usesAnsiNulls bit;
DECLARE @usesQuotedIdentifier bit;
DECLARE @overlapDefinition nvarchar(max);
-- Fill only after the read-only live definition has been reviewed and hashed.
DECLARE @expectedLiveDefinitionHash varbinary(32) = NULL;
DECLARE @expectedUsesAnsiNulls bit = NULL;
DECLARE @expectedUsesQuotedIdentifier bit = NULL;
-- Also capture the unchanged overlap trigger so the migration refuses to run
-- if that protection is absent, disabled, or differs from the reviewed body.
DECLARE @expectedOverlapTriggerHash varbinary(32) = NULL;

SELECT @oldDefinition = m.definition,
       @usesAnsiNulls = m.uses_ansi_nulls,
       @usesQuotedIdentifier = m.uses_quoted_identifier
FROM sys.sql_modules AS m
WHERE m.object_id = @targetObjectId;

IF @targetObjectId IS NULL OR @oldDefinition IS NULL
    THROW 51001, 'Expected trigger dbo.TR_OccurrenceInstructorAssignments_Validate was not found.', 1;

IF NOT EXISTS (
    SELECT 1 FROM sys.triggers
    WHERE object_id = @targetObjectId
      AND is_disabled = 0
      AND is_instead_of_trigger = 0
)
   OR (SELECT COUNT(*) FROM sys.trigger_events WHERE object_id = @targetObjectId) <> 2
   OR NOT EXISTS (SELECT 1 FROM sys.trigger_events
                  WHERE object_id = @targetObjectId AND type_desc = N'INSERT')
   OR NOT EXISTS (SELECT 1 FROM sys.trigger_events
                  WHERE object_id = @targetObjectId AND type_desc = N'UPDATE')
    THROW 51009, 'The validation trigger must be enabled, AFTER, and have exactly INSERT and UPDATE events.', 1;

IF @expectedLiveDefinitionHash IS NULL
   OR @expectedUsesAnsiNulls IS NULL
   OR @expectedUsesQuotedIdentifier IS NULL
    THROW 51002, 'Record the reviewed live trigger hash and SET options before migration; no change was made.', 1;

IF HASHBYTES('SHA2_256', CONVERT(varbinary(max), @oldDefinition)) <> @expectedLiveDefinitionHash
   OR @usesAnsiNulls <> @expectedUsesAnsiNulls
   OR @usesQuotedIdentifier <> @expectedUsesQuotedIdentifier
    THROW 51003, 'Live trigger definition or module SET options differ from the reviewed baseline; migration stopped.', 1;

IF @expectedUsesAnsiNulls <> 1 OR @expectedUsesQuotedIdentifier <> 1
    THROW 51005, 'This draft creates the revised trigger with ANSI_NULLS and QUOTED_IDENTIFIER ON; prepare a reviewed variant to preserve other live settings.', 1;

IF CHARINDEX(N'i.instructorId <> ta.instructorId', @oldDefinition) = 0
   OR CHARINDEX(N'ta.status <> ''Approved''', @oldDefinition) = 0
   OR CHARINDEX(N'u.userType <> ''Doctor''', @oldDefinition) = 0
   OR CHARINDEX(N'u.userType <> ''LabSupervisor''', @oldDefinition) = 0
    THROW 51004, 'Live trigger does not contain the expected reviewed baseline logic; migration stopped.', 1;

SELECT @overlapDefinition = m.definition
FROM sys.sql_modules m
WHERE m.object_id = OBJECT_ID(N'dbo.TR_OccurrenceInstructorAssignments_PreventOverlap', N'TR');
IF @overlapDefinition IS NULL OR @expectedOverlapTriggerHash IS NULL
    THROW 51007, 'Capture and review the live occurrence-overlap trigger before migration.', 1;
IF HASHBYTES('SHA2_256', CONVERT(varbinary(max), @overlapDefinition)) <> @expectedOverlapTriggerHash
    THROW 51008, 'The occurrence-overlap trigger differs from its reviewed baseline; migration stopped.', 1;
IF EXISTS (SELECT 1 FROM sys.triggers
           WHERE object_id = OBJECT_ID(N'dbo.TR_OccurrenceInstructorAssignments_PreventOverlap', N'TR')
             AND (is_disabled = 1 OR is_instead_of_trigger = 1))
   OR NOT EXISTS (SELECT 1 FROM sys.trigger_events
                  WHERE object_id = OBJECT_ID(N'dbo.TR_OccurrenceInstructorAssignments_PreventOverlap', N'TR')
                    AND type_desc = N'INSERT')
   OR NOT EXISTS (SELECT 1 FROM sys.trigger_events
                  WHERE object_id = OBJECT_ID(N'dbo.TR_OccurrenceInstructorAssignments_PreventOverlap', N'TR')
                    AND type_desc = N'UPDATE')
    THROW 51009, 'The occurrence-overlap trigger is disabled or has incompatible events.', 1;

IF NOT EXISTS (
    SELECT 1
    FROM sys.indexes i
    JOIN sys.index_columns ic ON ic.object_id = i.object_id AND ic.index_id = i.index_id
    JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
    WHERE i.object_id = OBJECT_ID(N'dbo.OccurrenceInstructorAssignments')
      AND i.name = N'UX_OccurrenceInstructor_Current'
      AND i.is_unique = 1 AND i.is_disabled = 0 AND i.has_filter = 1
      AND ic.key_ordinal = 1 AND ic.is_descending_key = 0 AND c.name = N'occurrenceId'
      AND (SELECT COUNT(*) FROM sys.index_columns k
           WHERE k.object_id = i.object_id AND k.index_id = i.index_id
             AND k.key_ordinal > 0) = 1
      AND REPLACE(REPLACE(REPLACE(REPLACE(UPPER(i.filter_definition), N'[', N''), N']', N''), N'(', N''), N')', N'')
          IN (N'ISCURRENT=1', N'ISCURRENT=(1)')
)
    THROW 51010, 'The unique one-current-instructor index is missing or differs from baseline.', 1;

DECLARE @ddl nvarchar(max) = N'
CREATE OR ALTER TRIGGER dbo.TR_OccurrenceInstructorAssignments_Validate
ON dbo.OccurrenceInstructorAssignments
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN dbo.SessionOccurrences so
            ON so.occurrenceId = i.occurrenceId
        JOIN dbo.Sessions s
            ON s.sessionId = so.sessionId
        JOIN dbo.TeachingAssignmentGroups sessionGroup
            ON sessionGroup.assignmentGroupId = s.assignmentGroupId
        JOIN dbo.TeachingAssignments sessionAssignment
            ON sessionAssignment.assignmentId = sessionGroup.assignmentId
        JOIN dbo.Users u
            ON u.userId = i.instructorId
        WHERE
            sessionAssignment.status <> ''Approved''
            OR (
                sessionAssignment.sessionType = ''Lecture''
                AND u.userType <> ''Doctor''
            )
            OR (
                sessionAssignment.sessionType = ''Practical''
                AND u.userType <> ''LabSupervisor''
            )
            OR (
                i.isCurrent = 1
                AND NOT EXISTS (
                    SELECT 1
                    FROM dbo.TeachingAssignments replacementAssignment
                    JOIN dbo.TeachingAssignmentGroups replacementGroup
                        ON replacementGroup.assignmentId = replacementAssignment.assignmentId
                    WHERE replacementAssignment.instructorId = i.instructorId
                      AND replacementAssignment.courseId = sessionAssignment.courseId
                      AND replacementAssignment.academicLevelId = sessionAssignment.academicLevelId
                      AND replacementAssignment.semesterId = sessionAssignment.semesterId
                      AND replacementAssignment.sessionType = sessionAssignment.sessionType
                      AND replacementAssignment.status = ''Approved''
                      AND replacementGroup.groupId = sessionGroup.groupId
                )
            )
    )
    BEGIN
        THROW 51006,
        ''Occurrence instructor requires an approved Teaching Assignment for the same course, level, semester, type, and group.'',
        1;
    END;
END;';

BEGIN TRY
    BEGIN TRANSACTION;
    EXEC sys.sp_executesql @ddl;
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
