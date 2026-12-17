CREATE DATABASE UniCalDB;
GO

USE UniCalDB;
GO

USE UniCalDB;
GO

-- 1. Users
CREATE TABLE Users (
    userId      INT                  IDENTITY(1,1) PRIMARY KEY,
    username    NVARCHAR(50)         NOT NULL UNIQUE,
    passwordHash NVARCHAR(255) NOT NULL,
    fullName NVARCHAR(150) NOT NULL,
    email NVARCHAR(254) NULL,
    phone NVARCHAR(30) NULL,

    userType VARCHAR(20) NOT NULL
        CHECK (userType IN ('Admin', 'Doctor', 'LabSupervisor', 'Student')),

    accountStatus VARCHAR(10) NOT NULL DEFAULT 'Active'
        CHECK (accountStatus IN ('Active', 'Inactive')),

    createdAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),
    lastLoginAt DATETIME2 NULL
);
GO

-- 2. Departments
CREATE TABLE Departments (
    departmentId INT IDENTITY(1,1) PRIMARY KEY,
    departmentName NVARCHAR(100) NOT NULL UNIQUE,
    description NVARCHAR(500) NULL,
    isActive BIT NOT NULL DEFAULT 1
);
GO


USE UniCalDB;
GO

-- 3. AcademicLevels
CREATE TABLE AcademicLevels (
    academicLevelId INT IDENTITY(1,1) PRIMARY KEY,
    levelName NVARCHAR(100) NOT NULL UNIQUE,
    isActive BIT NOT NULL DEFAULT 1
);
GO

-- 4. Semesters
CREATE TABLE Semesters (
    semesterId INT IDENTITY(1,1) PRIMARY KEY,
    semesterName NVARCHAR(100) NOT NULL,
    startDate DATE NOT NULL,
    endDate DATE NOT NULL,
    isActive BIT NOT NULL DEFAULT 1,

    CONSTRAINT CK_Semesters_Dates
        CHECK (endDate > startDate)
);
GO

-- 5. StudentGroups
CREATE TABLE StudentGroups (
    groupId INT IDENTITY(1,1) PRIMARY KEY,
    groupName NVARCHAR(100) NOT NULL,
    expectedStudentCount INT NOT NULL,
    departmentId INT NOT NULL,
    academicLevelId INT NOT NULL,
    isActive BIT NOT NULL DEFAULT 1,

    CONSTRAINT CK_StudentGroups_Count
        CHECK (expectedStudentCount > 0),

    CONSTRAINT FK_StudentGroups_Departments
        FOREIGN KEY (departmentId)
        REFERENCES Departments(departmentId),

    CONSTRAINT FK_StudentGroups_AcademicLevels
        FOREIGN KEY (academicLevelId)
        REFERENCES AcademicLevels(academicLevelId)
);
GO

-- 6. Courses
CREATE TABLE Courses (
    courseId INT IDENTITY(1,1) PRIMARY KEY,
    courseCode NVARCHAR(30) NOT NULL UNIQUE,
    courseName NVARCHAR(150) NOT NULL,
    description NVARCHAR(500) NULL,
    departmentId INT NOT NULL,
    isActive BIT NOT NULL DEFAULT 1,

    CONSTRAINT FK_Courses_Departments
        FOREIGN KEY (departmentId)
        REFERENCES Departments(departmentId)
);
GO

-- 7. StudentGroupMembership
CREATE TABLE StudentGroupMembership (
    membershipId INT IDENTITY(1,1) PRIMARY KEY,
    studentId INT NOT NULL,
    groupId INT NOT NULL,
    semesterId INT NOT NULL,
    startDate DATE NOT NULL,
    endDate DATE NULL,
    isActive BIT NOT NULL DEFAULT 1,

    CONSTRAINT CK_Membership_Dates
        CHECK (endDate IS NULL OR endDate >= startDate),

    CONSTRAINT FK_Membership_Users
        FOREIGN KEY (studentId)
        REFERENCES Users(userId),

    CONSTRAINT FK_Membership_Groups
        FOREIGN KEY (groupId)
        REFERENCES StudentGroups(groupId),

    CONSTRAINT FK_Membership_Semesters
        FOREIGN KEY (semesterId)
        REFERENCES Semesters(semesterId)
);
GO

-- 8. TeachingAssignments
CREATE TABLE TeachingAssignments (
    assignmentId INT IDENTITY(1,1) PRIMARY KEY,
    instructorId INT NOT NULL,
    courseId INT NOT NULL,
    academicLevelId INT NOT NULL,
    semesterId INT NOT NULL,

    sessionType VARCHAR(20) NOT NULL
        CHECK (sessionType IN ('Lecture', 'Practical')),

    status VARCHAR(20) NOT NULL DEFAULT 'Pending'
        CHECK (status IN ('Pending', 'Approved', 'Rejected')),

    submittedAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),
    reviewedByAdminId INT NULL,
    reviewedAt DATETIME2 NULL,
    decisionNotes NVARCHAR(500) NULL,

    CONSTRAINT FK_TeachingAssignments_Instructor
        FOREIGN KEY (instructorId)
        REFERENCES Users(userId),

    CONSTRAINT FK_TeachingAssignments_Courses
        FOREIGN KEY (courseId)
        REFERENCES Courses(courseId),

    CONSTRAINT FK_TeachingAssignments_Levels
        FOREIGN KEY (academicLevelId)
        REFERENCES AcademicLevels(academicLevelId),

    CONSTRAINT FK_TeachingAssignments_Semesters
        FOREIGN KEY (semesterId)
        REFERENCES Semesters(semesterId),

    CONSTRAINT FK_TeachingAssignments_Admin
        FOREIGN KEY (reviewedByAdminId)
        REFERENCES Users(userId)
);
GO

-- 9. TeachingAssignmentGroups
CREATE TABLE TeachingAssignmentGroups (
    assignmentGroupId INT IDENTITY(1,1) PRIMARY KEY,
    assignmentId INT NOT NULL,
    groupId INT NOT NULL,
    assignedAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),

    CONSTRAINT UQ_AssignmentGroup
        UNIQUE (assignmentId, groupId),

    CONSTRAINT FK_AssignmentGroups_Assignments
        FOREIGN KEY (assignmentId)
        REFERENCES TeachingAssignments(assignmentId),

    CONSTRAINT FK_AssignmentGroups_Groups
        FOREIGN KEY (groupId)
        REFERENCES StudentGroups(groupId)
);

Go


USE UniCalDB;
GO

-- 10. WeeklyAvailabilities
CREATE TABLE WeeklyAvailabilities (
    availabilityId INT IDENTITY(1,1) PRIMARY KEY,
    instructorId INT NOT NULL,
    submittedAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),
    effectiveFrom DATE NOT NULL,
    effectiveTo DATE NULL,
    isCurrent BIT NOT NULL DEFAULT 1,

    CONSTRAINT CK_WeeklyAvailabilities_Dates
        CHECK (effectiveTo IS NULL OR effectiveTo >= effectiveFrom),

    CONSTRAINT FK_WeeklyAvailabilities_Instructor
        FOREIGN KEY (instructorId)
        REFERENCES Users(userId)
);
GO

-- One current availability per instructor
CREATE UNIQUE INDEX UX_WeeklyAvailabilities_Current
ON WeeklyAvailabilities(instructorId)
WHERE isCurrent = 1;
GO

-- 11. AvailabilitySlots
CREATE TABLE AvailabilitySlots (
    slotId INT IDENTITY(1,1) PRIMARY KEY,
    availabilityId INT NOT NULL,
    dayOfWeek VARCHAR(15) NOT NULL,
    startTime TIME NOT NULL,
    endTime TIME NOT NULL,

    CONSTRAINT CK_AvailabilitySlots_Day
        CHECK (dayOfWeek IN
        ('Saturday', 'Sunday', 'Monday', 'Tuesday',
         'Wednesday', 'Thursday')),

    CONSTRAINT CK_AvailabilitySlots_Time
        CHECK (endTime > startTime),

    CONSTRAINT FK_AvailabilitySlots_Availability
        FOREIGN KEY (availabilityId)
        REFERENCES WeeklyAvailabilities(availabilityId)
);
GO

-- 12. AvailabilityChangeRequests
CREATE TABLE AvailabilityChangeRequests (
    requestId INT PRIMARY KEY,
    availabilityId INT NULL,

    CONSTRAINT FK_AvailabilityChangeRequests_Availability
        FOREIGN KEY (availabilityId)
        REFERENCES WeeklyAvailabilities(availabilityId)
);
GO

-- 13. ProposedAvailabilitySlots
CREATE TABLE ProposedAvailabilitySlots (
    proposedSlotId INT IDENTITY(1,1) PRIMARY KEY,
    requestId INT NOT NULL,
    dayOfWeek VARCHAR(15) NOT NULL,
    startTime TIME NOT NULL,
    endTime TIME NOT NULL,

    CONSTRAINT CK_ProposedSlots_Day
        CHECK (dayOfWeek IN
        ('Saturday', 'Sunday', 'Monday', 'Tuesday',
         'Wednesday', 'Thursday')),

    CONSTRAINT CK_ProposedSlots_Time
        CHECK (endTime > startTime),

    CONSTRAINT FK_ProposedSlots_Requests
        FOREIGN KEY (requestId)
        REFERENCES AvailabilityChangeRequests(requestId)
);
GO

-- 14. SchedulingConfigurations
CREATE TABLE SchedulingConfigurations (
    configurationId INT IDENTITY(1,1) PRIMARY KEY,
    isActive BIT NOT NULL DEFAULT 0,
    createdAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),
    updatedAt DATETIME2 NOT NULL DEFAULT SYSDATETIME()
);
GO

-- One active configuration only
CREATE UNIQUE INDEX UX_SchedulingConfigurations_Active
ON SchedulingConfigurations(isActive)
WHERE isActive = 1;
GO

-- 15. ConfiguredStudyDays
CREATE TABLE ConfiguredStudyDays (
    studyDayId INT IDENTITY(1,1) PRIMARY KEY,
    configurationId INT NOT NULL,
    dayOfWeek VARCHAR(15) NOT NULL,

    CONSTRAINT UQ_ConfiguredStudyDays
        UNIQUE (configurationId, dayOfWeek),

    CONSTRAINT CK_ConfiguredStudyDays_Day
        CHECK (dayOfWeek IN
        ('Saturday', 'Sunday', 'Monday', 'Tuesday',
         'Wednesday', 'Thursday')),

    CONSTRAINT FK_ConfiguredStudyDays_Configuration
        FOREIGN KEY (configurationId)
        REFERENCES SchedulingConfigurations(configurationId)
);
GO

-- 16. ConfiguredStartTimes
CREATE TABLE ConfiguredStartTimes (
    startTimeId INT IDENTITY(1,1) PRIMARY KEY,
    configurationId INT NOT NULL,
    startTime TIME NOT NULL,

    CONSTRAINT UQ_ConfiguredStartTimes
        UNIQUE (configurationId, startTime),

    CONSTRAINT FK_ConfiguredStartTimes_Configuration
        FOREIGN KEY (configurationId)
        REFERENCES SchedulingConfigurations(configurationId)
);
GO



USE UniCalDB;
GO

-- 17. Timetables
CREATE TABLE Timetables (
    timetableId INT IDENTITY(1,1) PRIMARY KEY,
    semesterId INT NOT NULL,
    createdByAdminId INT NOT NULL,
    versionNumber INT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'Draft',
    createdAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),
    publishedAt DATETIME2 NULL,

    CONSTRAINT UQ_Timetables_SemesterVersion
        UNIQUE (semesterId, versionNumber),

    CONSTRAINT CK_Timetables_Status
        CHECK (status IN ('Draft', 'Published', 'Archived')),

    CONSTRAINT CK_Timetables_Version
        CHECK (versionNumber > 0),

    CONSTRAINT FK_Timetables_Semesters
        FOREIGN KEY (semesterId)
        REFERENCES Semesters(semesterId),

    CONSTRAINT FK_Timetables_Admin
        FOREIGN KEY (createdByAdminId)
        REFERENCES Users(userId)
);
GO

-- One currently published timetable per semester
CREATE UNIQUE INDEX UX_Timetables_Published
ON Timetables(semesterId)
WHERE status = 'Published';
GO

-- 18. Sessions
CREATE TABLE Sessions (
    sessionId INT IDENTITY(1,1) PRIMARY KEY,
    timetableId INT NOT NULL,
    assignmentGroupId INT NOT NULL,

    recurrenceType VARCHAR(15) NOT NULL,
    dayOfWeek VARCHAR(15) NULL,
    weeklyStartTime TIME NULL,
    durationMinutes INT NOT NULL DEFAULT 120,

    CONSTRAINT CK_Sessions_Recurrence
        CHECK (recurrenceType IN ('Weekly', 'OneTime')),

    CONSTRAINT CK_Sessions_Duration
        CHECK (durationMinutes = 120),

    CONSTRAINT CK_Sessions_Day
        CHECK (
            dayOfWeek IS NULL OR
            dayOfWeek IN ('Saturday', 'Sunday', 'Monday',
                          'Tuesday', 'Wednesday', 'Thursday')
        ),

    CONSTRAINT CK_Sessions_RecurrenceDetails
        CHECK (
            (recurrenceType = 'Weekly'
             AND dayOfWeek IS NOT NULL
             AND weeklyStartTime IS NOT NULL)
            OR
            (recurrenceType = 'OneTime'
             AND dayOfWeek IS NULL
             AND weeklyStartTime IS NULL)
        ),

    CONSTRAINT FK_Sessions_Timetables
        FOREIGN KEY (timetableId)
        REFERENCES Timetables(timetableId),

    CONSTRAINT FK_Sessions_AssignmentGroups
        FOREIGN KEY (assignmentGroupId)
        REFERENCES TeachingAssignmentGroups(assignmentGroupId)
);
GO

-- 19. SessionOccurrences
CREATE TABLE SessionOccurrences (
    occurrenceId INT IDENTITY(1,1) PRIMARY KEY,
    sessionId INT NOT NULL,
    occurrenceDate DATE NOT NULL,
    startTime TIME NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'Scheduled',
    createdAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),

    CONSTRAINT UQ_SessionOccurrences_Date
        UNIQUE (sessionId, occurrenceDate),

    CONSTRAINT CK_SessionOccurrences_Status
        CHECK (status IN ('Scheduled', 'Cancelled')),

    CONSTRAINT FK_SessionOccurrences_Sessions
        FOREIGN KEY (sessionId)
        REFERENCES Sessions(sessionId)
);
GO

-- 20. OccurrenceInstructorAssignments
CREATE TABLE OccurrenceInstructorAssignments (
    occurrenceInstructorId INT IDENTITY(1,1) PRIMARY KEY,
    occurrenceId INT NOT NULL,
    instructorId INT NOT NULL,
    isCurrent BIT NOT NULL DEFAULT 1,
    assignedAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),

    CONSTRAINT FK_OccurrenceInstructor_Occurrences
        FOREIGN KEY (occurrenceId)
        REFERENCES SessionOccurrences(occurrenceId),

    CONSTRAINT FK_OccurrenceInstructor_Users
        FOREIGN KEY (instructorId)
        REFERENCES Users(userId)
);
GO

-- One current instructor assignment per occurrence
CREATE UNIQUE INDEX UX_OccurrenceInstructor_Current
ON OccurrenceInstructorAssignments(occurrenceId)
WHERE isCurrent = 1;
GO

-- 21. Resources
CREATE TABLE Resources (
    resourceId INT IDENTITY(1,1) PRIMARY KEY,
    resourceName NVARCHAR(150) NOT NULL,
    resourceCode NVARCHAR(50) NOT NULL UNIQUE,
    resourceType VARCHAR(30) NOT NULL,
    location NVARCHAR(200) NULL,
    capacity INT NOT NULL,
    availabilityStatus VARCHAR(20) NOT NULL DEFAULT 'Available',
    isActive BIT NOT NULL DEFAULT 1,

    CONSTRAINT CK_Resources_Type
        CHECK (resourceType IN
        ('Classroom', 'LectureHall', 'Auditorium', 'Laboratory')),

    CONSTRAINT CK_Resources_Capacity
        CHECK (capacity > 0),

    CONSTRAINT CK_Resources_Availability
        CHECK (availabilityStatus IN ('Available', 'Unavailable'))
);
GO

-- 22. Equipment
CREATE TABLE Equipment (
    equipmentId INT IDENTITY(1,1) PRIMARY KEY,
    resourceId INT NOT NULL,
    equipmentName NVARCHAR(150) NOT NULL,
    description NVARCHAR(500) NULL,
    quantity INT NOT NULL,

    CONSTRAINT CK_Equipment_Quantity
        CHECK (quantity > 0),

    CONSTRAINT FK_Equipment_Resources
        FOREIGN KEY (resourceId)
        REFERENCES Resources(resourceId)
);
GO

-- 23. ResourceAllocations
CREATE TABLE ResourceAllocations (
    allocationId INT IDENTITY(1,1) PRIMARY KEY,
    occurrenceId INT NOT NULL,
    resourceId INT NOT NULL,
    allocatedAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),
    releasedAt DATETIME2 NULL,
    status VARCHAR(15) NOT NULL DEFAULT 'Active',

    CONSTRAINT CK_ResourceAllocations_Status
        CHECK (status IN ('Active', 'Released')),

    CONSTRAINT CK_ResourceAllocations_ReleaseDate
        CHECK (
            (status = 'Active' AND releasedAt IS NULL)
            OR
            (status = 'Released' AND releasedAt IS NOT NULL)
        ),

    CONSTRAINT FK_ResourceAllocations_Occurrences
        FOREIGN KEY (occurrenceId)
        REFERENCES SessionOccurrences(occurrenceId),

    CONSTRAINT FK_ResourceAllocations_Resources
        FOREIGN KEY (resourceId)
        REFERENCES Resources(resourceId)
);
GO

-- One active resource allocation per occurrence
CREATE UNIQUE INDEX UX_ResourceAllocations_ActiveOccurrence
ON ResourceAllocations(occurrenceId)
WHERE status = 'Active';
GO

-- 24. MaintenancePeriods
CREATE TABLE MaintenancePeriods (
    maintenanceId INT IDENTITY(1,1) PRIMARY KEY,
    resourceId INT NOT NULL,
    startDateTime DATETIME2 NOT NULL,
    endDateTime DATETIME2 NOT NULL,
    description NVARCHAR(500) NULL,
    createdByAdminId INT NOT NULL,
    createdAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),

    CONSTRAINT CK_MaintenancePeriods_Dates
        CHECK (endDateTime > startDateTime),

    CONSTRAINT FK_MaintenancePeriods_Resources
        FOREIGN KEY (resourceId)
        REFERENCES Resources(resourceId),

    CONSTRAINT FK_MaintenancePeriods_Admin
        FOREIGN KEY (createdByAdminId)
        REFERENCES Users(userId)
);
GO




USE UniCalDB;
GO

-- 25. Requests
CREATE TABLE Requests (
    requestId INT IDENTITY(1,1) PRIMARY KEY,
    submittedByInstructorId INT NOT NULL,
    reviewedByAdminId INT NULL,
    submittedAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),

    status VARCHAR(20) NOT NULL DEFAULT 'Pending'
        CHECK (status IN ('Pending', 'Approved', 'Rejected', 'Cancelled')),

    reason NVARCHAR(1000) NULL,
    decisionNotes NVARCHAR(500) NULL,
    reviewedAt DATETIME2 NULL,

    CONSTRAINT FK_Requests_Submitter
        FOREIGN KEY (submittedByInstructorId)
        REFERENCES Users(userId),

    CONSTRAINT FK_Requests_Reviewer
        FOREIGN KEY (reviewedByAdminId)
        REFERENCES Users(userId)
);
GO

-- 26. SessionRequests
CREATE TABLE SessionRequests (
    requestId INT PRIMARY KEY,
    sessionId INT NULL,
    occurrenceId INT NULL,
    proposedResourceId INT NULL,

    requestType VARCHAR(30) NOT NULL
        CHECK (requestType IN (
            'AdditionalSession',
            'SessionModification',
            'ResourceChange',
            'OccurrenceCancellation',
            'ReplacementSession'
        )),

    changeScope VARCHAR(30) NULL,

    CONSTRAINT CK_SessionRequests_ChangeScope
        CHECK (changeScope IN (
            'OneOccurrence',
            'RemainingOccurrencesFromDate',
            'SelectedOccurrences'
        )),

    effectiveFromDate DATE NULL,

    CONSTRAINT FK_SessionRequests_Requests
        FOREIGN KEY (requestId)
        REFERENCES Requests(requestId),

    CONSTRAINT FK_SessionRequests_Sessions
        FOREIGN KEY (sessionId)
        REFERENCES Sessions(sessionId),

    CONSTRAINT FK_SessionRequests_Occurrences
        FOREIGN KEY (occurrenceId)
        REFERENCES SessionOccurrences(occurrenceId),

    CONSTRAINT FK_SessionRequests_Resources
        FOREIGN KEY (proposedResourceId)
        REFERENCES Resources(resourceId)
);
GO

-- 27. AdditionalSessionRequests
CREATE TABLE AdditionalSessionRequests (
    requestId INT PRIMARY KEY,
    assignmentGroupId INT NOT NULL,
    proposedDate DATE NOT NULL,
    proposedStartTime TIME NOT NULL,

    CONSTRAINT FK_AdditionalRequests_SessionRequests
        FOREIGN KEY (requestId)
        REFERENCES SessionRequests(requestId),

    CONSTRAINT FK_AdditionalRequests_AssignmentGroups
        FOREIGN KEY (assignmentGroupId)
        REFERENCES TeachingAssignmentGroups(assignmentGroupId)
);
GO

-- 28. SessionModificationRequests
CREATE TABLE SessionModificationRequests (
    requestId INT PRIMARY KEY,
    proposedDate DATE NULL,
    proposedDayOfWeek VARCHAR(15) NULL,
    proposedStartTime TIME NULL,

    CONSTRAINT CK_SessionModification_Day
        CHECK (
            proposedDayOfWeek IS NULL OR
            proposedDayOfWeek IN (
                'Saturday', 'Sunday', 'Monday',
                'Tuesday', 'Wednesday', 'Thursday'
            )
        ),

    CONSTRAINT FK_SessionModification_SessionRequests
        FOREIGN KEY (requestId)
        REFERENCES SessionRequests(requestId)
);
GO

-- 29. ResourceChangeRequests
CREATE TABLE ResourceChangeRequests (
    requestId INT PRIMARY KEY,

    CONSTRAINT FK_ResourceChange_SessionRequests
        FOREIGN KEY (requestId)
        REFERENCES SessionRequests(requestId)
);
GO

-- Selected occurrence IDs for a Resource Change request (non-contiguous sets are supported).
CREATE TABLE ResourceChangeRequestOccurrences (
    requestId INT NOT NULL,
    occurrenceId INT NOT NULL,

    CONSTRAINT PK_ResourceChangeRequestOccurrences
        PRIMARY KEY (requestId, occurrenceId),

    CONSTRAINT FK_ResourceChangeRequestOccurrences_ResourceChangeRequests
        FOREIGN KEY (requestId)
        REFERENCES ResourceChangeRequests(requestId),

    CONSTRAINT FK_ResourceChangeRequestOccurrences_SessionOccurrences
        FOREIGN KEY (occurrenceId)
        REFERENCES SessionOccurrences(occurrenceId)
);
GO

-- 30. OccurrenceCancellationRequests
CREATE TABLE OccurrenceCancellationRequests (
    requestId INT PRIMARY KEY,

    CONSTRAINT FK_Cancellation_SessionRequests
        FOREIGN KEY (requestId)
        REFERENCES SessionRequests(requestId)
);
GO

-- 31. ReplacementSessionRequests
CREATE TABLE ReplacementSessionRequests (
    requestId INT PRIMARY KEY,
    originalOccurrenceId INT NOT NULL,
    proposedDate DATE NOT NULL,
    proposedStartTime TIME NOT NULL,

    CONSTRAINT FK_ReplacementRequests_SessionRequests
        FOREIGN KEY (requestId)
        REFERENCES SessionRequests(requestId),

    CONSTRAINT FK_ReplacementRequests_OriginalOccurrence
        FOREIGN KEY (originalOccurrenceId)
        REFERENCES SessionOccurrences(occurrenceId)
);
GO



USE UniCalDB;
GO

-- 32. RequestStatusHistory
CREATE TABLE RequestStatusHistory (
    historyId INT IDENTITY(1,1) PRIMARY KEY,
    requestId INT NOT NULL,
    oldStatus VARCHAR(20) NULL,
    newStatus VARCHAR(20) NOT NULL,
    changedByUserId INT NOT NULL,
    changedAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),
    notes NVARCHAR(500) NULL,

    CONSTRAINT FK_RequestStatusHistory_Requests
        FOREIGN KEY (requestId)
        REFERENCES Requests(requestId),

    CONSTRAINT FK_RequestStatusHistory_Users
        FOREIGN KEY (changedByUserId)
        REFERENCES Users(userId)
);
GO

-- 33. RequestValidationRecords
CREATE TABLE RequestValidationRecords (
    validationId INT IDENTITY(1,1) PRIMARY KEY,
    requestId INT NOT NULL,

    validationStage VARCHAR(10) NOT NULL
        CHECK (validationStage IN ('Initial', 'Final')),

    validationResult VARCHAR(10) NOT NULL
        CHECK (validationResult IN ('Passed', 'Failed')),

    details NVARCHAR(MAX) NULL,
    checkedAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),
    validatedByUserId INT NULL,

    CONSTRAINT FK_ValidationRecords_Requests
        FOREIGN KEY (requestId)
        REFERENCES Requests(requestId),

    CONSTRAINT FK_ValidationRecords_Users
        FOREIGN KEY (validatedByUserId)
        REFERENCES Users(userId)
);
GO

-- 34. SessionChangeHistory
CREATE TABLE SessionChangeHistory (
    changeHistoryId INT IDENTITY(1,1) PRIMARY KEY,
    sessionId INT NULL,
    occurrenceId INT NULL,
    requestId INT NULL,
    changedByAdminId INT NOT NULL,
    changeType VARCHAR(40) NOT NULL,
    changeScope VARCHAR(30) NOT NULL,
    previousValues NVARCHAR(MAX) NULL,
    newValues NVARCHAR(MAX) NULL,
    changedAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),

    CONSTRAINT CK_SessionChangeHistory_Target
        CHECK (sessionId IS NOT NULL OR occurrenceId IS NOT NULL),

    CONSTRAINT FK_SessionChangeHistory_Sessions
        FOREIGN KEY (sessionId)
        REFERENCES Sessions(sessionId),

    CONSTRAINT FK_SessionChangeHistory_Occurrences
        FOREIGN KEY (occurrenceId)
        REFERENCES SessionOccurrences(occurrenceId),

    CONSTRAINT FK_SessionChangeHistory_Requests
        FOREIGN KEY (requestId)
        REFERENCES Requests(requestId),

    CONSTRAINT FK_SessionChangeHistory_Admin
        FOREIGN KEY (changedByAdminId)
        REFERENCES Users(userId)
);
GO

-- 35. ReplacementLinks
CREATE TABLE ReplacementLinks (
    replacementLinkId INT IDENTITY(1,1) PRIMARY KEY,
    originalOccurrenceId INT NOT NULL UNIQUE,
    replacementOccurrenceId INT NOT NULL UNIQUE,
    createdAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),

    CONSTRAINT CK_ReplacementLinks_DifferentOccurrences
        CHECK (originalOccurrenceId <> replacementOccurrenceId),

    CONSTRAINT FK_ReplacementLinks_Original
        FOREIGN KEY (originalOccurrenceId)
        REFERENCES SessionOccurrences(occurrenceId),

    CONSTRAINT FK_ReplacementLinks_Replacement
        FOREIGN KEY (replacementOccurrenceId)
        REFERENCES SessionOccurrences(occurrenceId)
);
GO

-- 36. Notifications
CREATE TABLE Notifications (
    notificationId INT IDENTITY(1,1) PRIMARY KEY,
    userId INT NOT NULL,
    requestId INT NULL,
    occurrenceId INT NULL,
    title NVARCHAR(200) NOT NULL,
    message NVARCHAR(1000) NOT NULL,
    notificationType VARCHAR(40) NOT NULL,
    createdAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),
    isRead BIT NOT NULL DEFAULT 0,
    readAt DATETIME2 NULL,

    CONSTRAINT FK_Notifications_Users
        FOREIGN KEY (userId)
        REFERENCES Users(userId),

    CONSTRAINT FK_Notifications_Requests
        FOREIGN KEY (requestId)
        REFERENCES Requests(requestId),

    CONSTRAINT FK_Notifications_Occurrences
        FOREIGN KEY (occurrenceId)
        REFERENCES SessionOccurrences(occurrenceId)
);
GO

-- 37. AuditLogs
CREATE TABLE AuditLogs (
    auditLogId INT IDENTITY(1,1) PRIMARY KEY,
    userId INT NOT NULL,
    action NVARCHAR(100) NOT NULL,
    entityType NVARCHAR(100) NOT NULL,
    entityId INT NULL,
    previousValues NVARCHAR(MAX) NULL,
    newValues NVARCHAR(MAX) NULL,
    performedAt DATETIME2 NOT NULL DEFAULT SYSDATETIME(),

    CONSTRAINT FK_AuditLogs_Users
        FOREIGN KEY (userId)
        REFERENCES Users(userId)
);
GO




USE UniCalDB;
GO

-- 1. Validate JSON stored in SessionChangeHistory
ALTER TABLE SessionChangeHistory
ADD CONSTRAINT CK_SessionChangeHistory_PreviousJSON
CHECK (
    previousValues IS NULL OR ISJSON(previousValues) = 1
);
GO

ALTER TABLE SessionChangeHistory
ADD CONSTRAINT CK_SessionChangeHistory_NewJSON
CHECK (
    newValues IS NULL OR ISJSON(newValues) = 1
);
GO

-- 2. Validate JSON stored in AuditLogs
ALTER TABLE AuditLogs
ADD CONSTRAINT CK_AuditLogs_PreviousJSON
CHECK (
    previousValues IS NULL OR ISJSON(previousValues) = 1
);
GO

ALTER TABLE AuditLogs
ADD CONSTRAINT CK_AuditLogs_NewJSON
CHECK (
    newValues IS NULL OR ISJSON(newValues) = 1
);
GO

-- 3. Validate at least one modification value
ALTER TABLE SessionModificationRequests
ADD CONSTRAINT CK_SessionModification_AtLeastOneChange
CHECK (
    proposedDate IS NOT NULL
    OR proposedDayOfWeek IS NOT NULL
    OR proposedStartTime IS NOT NULL
);
GO

-- 4. An occurrence-specific request must reference its session
ALTER TABLE SessionRequests
ADD CONSTRAINT CK_SessionRequests_OccurrenceTarget
CHECK (
    occurrenceId IS NULL OR sessionId IS NOT NULL
);
GO

-- 5. Validate notification read status
ALTER TABLE Notifications
ADD CONSTRAINT CK_Notifications_ReadStatus
CHECK (
    (isRead = 0 AND readAt IS NULL)
    OR
    (isRead = 1 AND readAt IS NOT NULL)
);
GO

PRINT 'Additional integrity constraints created successfully.';
GO





USE UniCalDB;
GO

-- 1. Validate Student Membership
CREATE TRIGGER TR_StudentGroupMembership_ValidateRole
ON StudentGroupMembership
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Users u ON u.userId = i.studentId
        WHERE u.userType <> 'Student'
    )
    BEGIN
        THROW 50001, 'Only Students can have Student Group Membership.', 1;
    END
END;
GO

-- 2. Validate Teaching Assignment Roles
CREATE TRIGGER TR_TeachingAssignments_ValidateRoles
ON TeachingAssignments
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Users u ON u.userId = i.instructorId
        WHERE
            (i.sessionType = 'Lecture' AND u.userType <> 'Doctor')
            OR
            (i.sessionType = 'Practical' AND u.userType <> 'LabSupervisor')
    )
    BEGIN
        THROW 50002, 'Instructor role does not match the session type.', 1;
    END;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Users u ON u.userId = i.reviewedByAdminId
        WHERE i.reviewedByAdminId IS NOT NULL
          AND u.userType <> 'Admin'
    )
    BEGIN
        THROW 50003, 'Only Admin can review Teaching Assignments.', 1;
    END
END;
GO

-- 3. Validate Timetable Creator
CREATE TRIGGER TR_Timetables_ValidateAdmin
ON Timetables
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Users u ON u.userId = i.createdByAdminId
        WHERE u.userType <> 'Admin'
    )
    BEGIN
        THROW 50004, 'Only Admin can create or manage Timetables.', 1;
    END
END;
GO

-- 4. Validate Maintenance Creator
CREATE TRIGGER TR_MaintenancePeriods_ValidateAdmin
ON MaintenancePeriods
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Users u ON u.userId = i.createdByAdminId
        WHERE u.userType <> 'Admin'
    )
    BEGIN
        THROW 50005, 'Only Admin can create Maintenance Periods.', 1;
    END
END;
GO

PRINT 'User role validation triggers created successfully.';
GO




USE UniCalDB;
GO

-- 1. Validate Request Submitter and Reviewer Roles
CREATE TRIGGER TR_Requests_ValidateRoles
ON Requests
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    -- Only Doctors and Lab Supervisors can submit requests
    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Users u
            ON u.userId = i.submittedByInstructorId
        WHERE u.userType NOT IN ('Doctor', 'LabSupervisor')
    )
    BEGIN
        THROW 50006,
        'Only Doctors and Lab Supervisors can submit requests.', 1;
    END;

    -- Only Admins can review requests
    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Users u
            ON u.userId = i.reviewedByAdminId
        WHERE i.reviewedByAdminId IS NOT NULL
          AND u.userType <> 'Admin'
    )
    BEGIN
        THROW 50007,
        'Only Admin can review requests.', 1;
    END;
END;
GO

-- 2. Validate Session Change History Admin
CREATE TRIGGER TR_SessionChangeHistory_ValidateAdmin
ON SessionChangeHistory
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Users u
            ON u.userId = i.changedByAdminId
        WHERE u.userType <> 'Admin'
    )
    BEGIN
        THROW 50008,
        'Only Admin can perform official session changes.', 1;
    END;
END;
GO

PRINT 'Request and Session Change History validation triggers created successfully.';
GO



USE UniCalDB;
GO

CREATE TRIGGER TR_Sessions_ValidateTeachingAssignment
ON Sessions
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN TeachingAssignmentGroups tag
            ON tag.assignmentGroupId = i.assignmentGroupId
        JOIN TeachingAssignments ta
            ON ta.assignmentId = tag.assignmentId
        JOIN Timetables t
            ON t.timetableId = i.timetableId
        WHERE ta.status <> 'Approved'
           OR ta.semesterId <> t.semesterId
    )
    BEGIN
        THROW 50009,
        'Session must use an approved Teaching Assignment from the same semester.',
        1;
    END;
END;
GO

PRINT 'Session Teaching Assignment validation trigger created successfully.';
GO



USE UniCalDB;
GO

CREATE OR ALTER TRIGGER TR_OccurrenceInstructorAssignments_Validate
ON OccurrenceInstructorAssignments
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN SessionOccurrences so
            ON so.occurrenceId = i.occurrenceId
        JOIN Sessions s
            ON s.sessionId = so.sessionId
        JOIN TeachingAssignmentGroups tag
            ON tag.assignmentGroupId = s.assignmentGroupId
        JOIN TeachingAssignments ta
            ON ta.assignmentId = tag.assignmentId
        JOIN Users u
            ON u.userId = i.instructorId
        WHERE
            ta.status <> 'Approved'
            OR i.instructorId <> ta.instructorId
            OR (
                ta.sessionType = 'Lecture'
                AND u.userType <> 'Doctor'
            )
            OR (
                ta.sessionType = 'Practical'
                AND u.userType <> 'LabSupervisor'
            )
    )
    BEGIN
        THROW 50010,
        'Occurrence instructor must match the approved Teaching Assignment and session type.',
        1;
    END;
END;
GO





USE UniCalDB;
GO

-- 1. Prevent overlapping current availability slots
CREATE OR ALTER TRIGGER TR_AvailabilitySlots_PreventOverlap
ON AvailabilitySlots
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM AvailabilitySlots a
        JOIN AvailabilitySlots b
            ON a.availabilityId = b.availabilityId
           AND a.dayOfWeek = b.dayOfWeek
           AND a.slotId <> b.slotId
           AND a.startTime < b.endTime
           AND b.startTime < a.endTime
        WHERE EXISTS (
            SELECT 1
            FROM inserted i
            WHERE i.slotId = a.slotId
               OR i.slotId = b.slotId
        )
    )
    BEGIN
        THROW 50011,
        'Availability slots cannot overlap on the same day.',
        1;
    END;
END;
GO

-- 2. Prevent overlapping proposed availability slots
CREATE OR ALTER TRIGGER TR_ProposedAvailabilitySlots_PreventOverlap
ON ProposedAvailabilitySlots
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM ProposedAvailabilitySlots a
        JOIN ProposedAvailabilitySlots b
            ON a.requestId = b.requestId
           AND a.dayOfWeek = b.dayOfWeek
           AND a.proposedSlotId <> b.proposedSlotId
           AND a.startTime < b.endTime
           AND b.startTime < a.endTime
        WHERE EXISTS (
            SELECT 1
            FROM inserted i
            WHERE i.proposedSlotId = a.proposedSlotId
               OR i.proposedSlotId = b.proposedSlotId
        )
    )
    BEGIN
        THROW 50012,
        'Proposed availability slots cannot overlap within the same request.',
        1;
    END;
END;
GO

PRINT 'Availability overlap validation triggers created successfully.';
GO



USE UniCalDB;
GO

CREATE OR ALTER TRIGGER TR_ResourceAllocations_Validate
ON ResourceAllocations
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    -- 1. Prevent overlapping allocations
    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN ResourceAllocations existing
            ON existing.resourceId = i.resourceId
           AND existing.allocationId <> i.allocationId
           AND existing.status = 'Active'

        JOIN SessionOccurrences newOccurrence
            ON newOccurrence.occurrenceId = i.occurrenceId
        JOIN Sessions newSession
            ON newSession.sessionId = newOccurrence.sessionId

        JOIN SessionOccurrences oldOccurrence
            ON oldOccurrence.occurrenceId = existing.occurrenceId
        JOIN Sessions oldSession
            ON oldSession.sessionId = oldOccurrence.sessionId

        CROSS APPLY (
            SELECT
                DATEADD(
                    SECOND,
                    DATEDIFF(SECOND, CAST('00:00:00' AS TIME), newOccurrence.startTime),
                    CAST(newOccurrence.occurrenceDate AS DATETIME2)
                ) AS newStart
        ) newStartCalc

        CROSS APPLY (
            SELECT DATEADD(
                MINUTE,
                newSession.durationMinutes,
                newStartCalc.newStart
            ) AS newEnd
        ) newEndCalc

        CROSS APPLY (
            SELECT
                DATEADD(
                    SECOND,
                    DATEDIFF(SECOND, CAST('00:00:00' AS TIME), oldOccurrence.startTime),
                    CAST(oldOccurrence.occurrenceDate AS DATETIME2)
                ) AS oldStart
        ) oldStartCalc

        CROSS APPLY (
            SELECT DATEADD(
                MINUTE,
                oldSession.durationMinutes,
                oldStartCalc.oldStart
            ) AS oldEnd
        ) oldEndCalc

        WHERE i.status = 'Active'
          AND newStartCalc.newStart < oldEndCalc.oldEnd
          AND oldStartCalc.oldStart < newEndCalc.newEnd
    )
    BEGIN
        THROW 50013,
        'Resource is already allocated during an overlapping session.',
        1;
    END;

    -- 2. Prevent allocation of unavailable resources
    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Resources r
            ON r.resourceId = i.resourceId
        WHERE i.status = 'Active'
          AND (
              r.availabilityStatus <> 'Available'
              OR r.isActive = 0
          )
    )
    BEGIN
        THROW 50014,
        'Cannot allocate an unavailable or inactive resource.',
        1;
    END;

    -- 3. Prevent allocation during maintenance
    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN SessionOccurrences so
            ON so.occurrenceId = i.occurrenceId
        JOIN Sessions s
            ON s.sessionId = so.sessionId
        JOIN MaintenancePeriods mp
            ON mp.resourceId = i.resourceId

        CROSS APPLY (
            SELECT
                DATEADD(
                    SECOND,
                    DATEDIFF(SECOND, CAST('00:00:00' AS TIME), so.startTime),
                    CAST(so.occurrenceDate AS DATETIME2)
                ) AS sessionStart
        ) startCalc

        CROSS APPLY (
            SELECT DATEADD(
                MINUTE,
                s.durationMinutes,
                startCalc.sessionStart
            ) AS sessionEnd
        ) endCalc

        WHERE i.status = 'Active'
          AND startCalc.sessionStart < mp.endDateTime
          AND mp.startDateTime < endCalc.sessionEnd
    )
    BEGIN
        THROW 50015,
        'Cannot allocate a resource during its maintenance period.',
        1;
    END;
END;
GO

PRINT 'Resource allocation validation trigger created successfully.';
GO





USE UniCalDB;
GO

CREATE OR ALTER TRIGGER TR_OccurrenceInstructorAssignments_PreventOverlap
ON OccurrenceInstructorAssignments
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i

        JOIN SessionOccurrences newOccurrence
            ON newOccurrence.occurrenceId = i.occurrenceId

        JOIN Sessions newSession
            ON newSession.sessionId = newOccurrence.sessionId

        JOIN SessionOccurrences otherOccurrence
            ON otherOccurrence.occurrenceId <> newOccurrence.occurrenceId
           AND otherOccurrence.status = 'Scheduled'

        JOIN Sessions otherSession
            ON otherSession.sessionId = otherOccurrence.sessionId

        JOIN OccurrenceInstructorAssignments otherInstructor
            ON otherInstructor.occurrenceId = otherOccurrence.occurrenceId
           AND otherInstructor.instructorId = i.instructorId
           AND otherInstructor.isCurrent = 1

        CROSS APPLY (
            SELECT DATEADD(
                SECOND,
                DATEDIFF(SECOND, CAST('00:00:00' AS TIME), newOccurrence.startTime),
                CAST(newOccurrence.occurrenceDate AS DATETIME2)
            ) AS newStart
        ) a

        CROSS APPLY (
            SELECT DATEADD(
                MINUTE, newSession.durationMinutes, a.newStart
            ) AS newEnd
        ) b

        CROSS APPLY (
            SELECT DATEADD(
                SECOND,
                DATEDIFF(SECOND, CAST('00:00:00' AS TIME), otherOccurrence.startTime),
                CAST(otherOccurrence.occurrenceDate AS DATETIME2)
            ) AS otherStart
        ) c

        CROSS APPLY (
            SELECT DATEADD(
                MINUTE, otherSession.durationMinutes, c.otherStart
            ) AS otherEnd
        ) d

        WHERE i.isCurrent = 1
          AND newOccurrence.status = 'Scheduled'
          AND a.newStart < d.otherEnd
          AND c.otherStart < b.newEnd
    )
    BEGIN
        THROW 50016,
        'Instructor already has another session during this time.',
        1;
    END;
END;
GO





USE UniCalDB;
GO

CREATE OR ALTER TRIGGER TR_SessionOccurrences_PreventGroupOverlap
ON SessionOccurrences
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i

        JOIN Sessions newSession
            ON newSession.sessionId = i.sessionId

        JOIN TeachingAssignmentGroups newTag
            ON newTag.assignmentGroupId = newSession.assignmentGroupId

        JOIN SessionOccurrences otherOccurrence
            ON otherOccurrence.occurrenceId <> i.occurrenceId
           AND otherOccurrence.status = 'Scheduled'

        JOIN Sessions otherSession
            ON otherSession.sessionId = otherOccurrence.sessionId

        JOIN TeachingAssignmentGroups otherTag
            ON otherTag.assignmentGroupId = otherSession.assignmentGroupId
           AND otherTag.groupId = newTag.groupId

        CROSS APPLY (
            SELECT DATEADD(
                SECOND,
                DATEDIFF(SECOND, CAST('00:00:00' AS TIME), i.startTime),
                CAST(i.occurrenceDate AS DATETIME2)
            ) AS newStart
        ) a

        CROSS APPLY (
            SELECT DATEADD(
                MINUTE,
                newSession.durationMinutes,
                a.newStart
            ) AS newEnd
        ) b

        CROSS APPLY (
            SELECT DATEADD(
                SECOND,
                DATEDIFF(SECOND, CAST('00:00:00' AS TIME), otherOccurrence.startTime),
                CAST(otherOccurrence.occurrenceDate AS DATETIME2)
            ) AS otherStart
        ) c

        CROSS APPLY (
            SELECT DATEADD(
                MINUTE,
                otherSession.durationMinutes,
                c.otherStart
            ) AS otherEnd
        ) d

        WHERE i.status = 'Scheduled'
          AND a.newStart < d.otherEnd
          AND c.otherStart < b.newEnd
    )
    BEGIN
        THROW 50017,
        'Student Group already has another session during this time.',
        1;
    END;
END;
GO




USE UniCalDB;
GO

CREATE OR ALTER TRIGGER TR_ResourceAllocations_ValidateTypeAndCapacity
ON ResourceAllocations
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Resources r
            ON r.resourceId = i.resourceId
        JOIN SessionOccurrences so
            ON so.occurrenceId = i.occurrenceId
        JOIN Sessions s
            ON s.sessionId = so.sessionId
        JOIN TeachingAssignmentGroups tag
            ON tag.assignmentGroupId = s.assignmentGroupId
        JOIN StudentGroups sg
            ON sg.groupId = tag.groupId
        JOIN TeachingAssignments ta
            ON ta.assignmentId = tag.assignmentId
        WHERE i.status = 'Active'
          AND (
              (
                  ta.sessionType = 'Lecture'
                  AND r.resourceType NOT IN (
                      'Classroom',
                      'LectureHall',
                      'Auditorium'
                  )
              )
              OR
              (
                  ta.sessionType = 'Practical'
                  AND r.resourceType <> 'Laboratory'
              )
              OR
              r.capacity < sg.expectedStudentCount
          )
    )
    BEGIN
        THROW 50018,
        'Resource type or capacity is incompatible with the session.',
        1;
    END;
END;
GO



USE UniCalDB;
GO

CREATE OR ALTER TRIGGER TR_SessionOccurrences_ValidateDate
ON SessionOccurrences
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Sessions s
            ON s.sessionId = i.sessionId
        JOIN Timetables t
            ON t.timetableId = s.timetableId
        JOIN Semesters sem
            ON sem.semesterId = t.semesterId
        WHERE
            i.occurrenceDate < sem.startDate
            OR i.occurrenceDate > sem.endDate
    )
    BEGIN
        THROW 50019,
        'Session occurrence date must be within the semester dates.',
        1;
    END;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Sessions s
            ON s.sessionId = i.sessionId
        WHERE
            s.recurrenceType = 'Weekly'
            AND (
                DATENAME(WEEKDAY, i.occurrenceDate) <> s.dayOfWeek
                OR DATENAME(WEEKDAY, i.occurrenceDate) = 'Friday'
            )
    )
    BEGIN
        THROW 50020,
        'Weekly occurrence date must match the session day and cannot be Friday.',
        1;
    END;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        WHERE DATENAME(WEEKDAY, i.occurrenceDate) = 'Friday'
    )
    BEGIN
        THROW 50021,
        'Sessions cannot be scheduled on Friday.',
        1;
    END;
END;
GO






USE UniCalDB;
GO

CREATE OR ALTER TRIGGER TR_SessionOccurrences_ValidateScheduleConfiguration
ON SessionOccurrences
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN Sessions s
            ON s.sessionId = i.sessionId
        JOIN Timetables t
            ON t.timetableId = s.timetableId
        JOIN SchedulingConfigurations sc
            ON sc.isActive = 1
        WHERE
            NOT EXISTS (
                SELECT 1
                FROM ConfiguredStudyDays csd
                WHERE csd.configurationId = sc.configurationId
                  AND csd.dayOfWeek =
                      DATENAME(WEEKDAY, i.occurrenceDate)
            )
            OR NOT EXISTS (
                SELECT 1
                FROM ConfiguredStartTimes cst
                WHERE cst.configurationId = sc.configurationId
                  AND cst.startTime = i.startTime
            )
    )
    BEGIN
        THROW 50022,
        'Session day or start time is not allowed by the active scheduling configuration.',
        1;
    END;
END;
GO






USE UniCalDB;
GO

-- Check for orphan records first
IF EXISTS (
    SELECT 1
    FROM AvailabilityChangeRequests acr
    LEFT JOIN Requests r
        ON r.requestId = acr.requestId
    WHERE r.requestId IS NULL
)
BEGIN
    THROW 50023,
    'Cannot add Foreign Key: orphan Availability Change Requests exist.',
    1;
END;
GO

-- Add the missing Foreign Key
IF NOT EXISTS (
    SELECT 1
    FROM sys.foreign_keys
    WHERE name = 'FK_AvailabilityChangeRequests_Requests'
)
BEGIN
    ALTER TABLE AvailabilityChangeRequests
    WITH CHECK
    ADD CONSTRAINT FK_AvailabilityChangeRequests_Requests
    FOREIGN KEY (requestId)
    REFERENCES Requests(requestId);
END;
GO

PRINT 'Availability Change Requests Foreign Key added successfully.';
GO









