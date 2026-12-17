package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.AccountStatus;
import com.unical.model.Admin;
import com.unical.model.AuthenticationCredentials;
import com.unical.model.Doctor;
import com.unical.model.LabSupervisor;
import com.unical.model.Student;
import com.unical.model.User;
import com.unical.model.UserRole;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Users table access. Password hashes are returned only by credential lookups. */
public final class UserRepository extends JdbcRepositorySupport {
    private static final String USER_COLUMNS = "userId,username,fullName,email,phone,userType,accountStatus,createdAt,lastLoginAt";
    private static final String CREDENTIAL_COLUMNS = USER_COLUMNS + ",passwordHash";

    public UserRepository(DatabaseConfig config) { super(config); }

    public Optional<User> findById(int id) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement("SELECT " + USER_COLUMNS + " FROM Users WHERE userId=?")) {
            p.setInt(1,id);
            try (ResultSet r=p.executeQuery()) { return r.next() ? Optional.of(mapUser(r)) : Optional.empty(); }
        } catch (SQLException e) { throw failure("find user",e); }
    }

    public Optional<User> findByUsername(String username) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement("SELECT " + USER_COLUMNS + " FROM Users WHERE username=?")) {
            p.setString(1,username);
            try (ResultSet r=p.executeQuery()) { return r.next() ? Optional.of(mapUser(r)) : Optional.empty(); }
        } catch (SQLException e) { throw failure("find user by username",e); }
    }

    /** Authentication-only lookup. Keep its result out of controllers and general user listings. */
    public Optional<AuthenticationCredentials> findCredentialsByUsername(String username) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement("SELECT " + CREDENTIAL_COLUMNS + " FROM Users WHERE username=?")) {
            p.setString(1,username);
            try (ResultSet r=p.executeQuery()) {
                return r.next() ? Optional.of(new AuthenticationCredentials(mapUser(r),r.getString("passwordHash"))) : Optional.empty();
            }
        } catch (SQLException e) { throw failure("load authentication credentials",e); }
    }

    /** Authentication-only email lookup. SQL Server collation controls case comparison. */
    public Optional<AuthenticationCredentials> findCredentialsByEmail(String email) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement("SELECT " + CREDENTIAL_COLUMNS + " FROM Users WHERE email=?")) {
            p.setString(1, email);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) return Optional.empty();
                AuthenticationCredentials credentials = new AuthenticationCredentials(mapUser(r), r.getString("passwordHash"));
                if (r.next()) throw new SQLException("Multiple user accounts share this email address");
                return Optional.of(credentials);
            }
        } catch (SQLException e) { throw failure("load authentication credentials by email", e); }
    }

    /** Application-level duplicate check; the filtered unique index remains the concurrency-safe guard. */
    public boolean emailExists(String email, Integer exceptUserId) {
        String sql = "SELECT TOP 1 userId FROM Users WHERE email=?"
                + (exceptUserId == null ? "" : " AND userId<>?");
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, email);
            if (exceptUserId != null) p.setInt(2, exceptUserId);
            try (ResultSet r = p.executeQuery()) { return r.next(); }
        } catch (SQLException e) { throw failure("check email availability", e); }
    }

    public List<User> findAll() {
        try (Connection c=JdbcConnectionFactory.openConnection(config);
             PreparedStatement p=c.prepareStatement("SELECT " + USER_COLUMNS + " FROM Users ORDER BY userId");
             ResultSet r=p.executeQuery()) {
            List<User> users=new ArrayList<>();
            while(r.next()) users.add(mapUser(r));
            return List.copyOf(users);
        } catch(SQLException e) { throw failure("list users",e); }
    }

    public boolean hasAdminAccount() {
        try(Connection c=JdbcConnectionFactory.openConnection(config);
            PreparedStatement p=c.prepareStatement("SELECT TOP 1 userId FROM Users WHERE userType='Admin'");
            ResultSet r=p.executeQuery()) { return r.next(); }
        catch(SQLException e) { throw failure("check for Admin account",e); }
    }

    /** Creates non-admin accounts only; first Admin provisioning has a separate locked path. */
    public int insert(User user, String encodedPasswordHash) {
        if (user.role()==UserRole.ADMIN) throw new IllegalArgumentException("Admin creation is reserved for initial setup");
        requireArgon2idHash(encodedPasswordHash);
        String sql="INSERT INTO Users (username,passwordHash,fullName,email,phone,userType,accountStatus) VALUES (?,?,?,?,?,?,?)";
        return insert(sql,p->{ p.setString(1,user.username()); p.setString(2,encodedPasswordHash); p.setString(3,user.fullName());
            nullableString(p,4,user.email()); nullableString(p,5,user.phone()); p.setString(6,user.role().databaseValue());
            p.setString(7,user.accountStatus().databaseValue()); });
    }

    /** Updates editable account details without touching credentials or database-managed timestamps. */
    public void update(User user) {
        requireManageableUser(user);
        execute("update user", "UPDATE Users SET username=?,fullName=?,email=?,phone=?,accountStatus=? WHERE userId=? AND userType=? AND userType<>'Admin' AND (?='Active' OR accountStatus='Inactive')",
                p->{ p.setString(1,user.username()); p.setString(2,user.fullName()); nullableString(p,3,user.email());
                    nullableString(p,4,user.phone()); p.setString(5,user.accountStatus().databaseValue()); p.setInt(6,user.userId());
                    p.setString(7,user.role().databaseValue()); p.setString(8,user.accountStatus().databaseValue()); });
    }

    /** Deactivation preserves all foreign-key and historical relationships. */
    public void deactivate(int userId) {
        String dependencyQuery = "SELECT TOP 1 1 FROM Sessions s "
                + "JOIN Timetables t ON t.timetableId=s.timetableId "
                + "JOIN TeachingAssignmentGroups tag ON tag.assignmentGroupId=s.assignmentGroupId "
                + "JOIN TeachingAssignments ta ON ta.assignmentId=tag.assignmentId "
                + "JOIN SessionOccurrences o ON o.sessionId=s.sessionId "
                + "WHERE t.status='Published' AND o.status='Scheduled' "
                + "AND (o.occurrenceDate>CONVERT(date,SYSDATETIME()) OR "
                + "(o.occurrenceDate=CONVERT(date,SYSDATETIME()) AND o.startTime>CONVERT(time,SYSDATETIME()))) "
                + "AND ((ta.instructorId=? AND NOT EXISTS (SELECT 1 FROM OccurrenceInstructorAssignments oi "
                + "WHERE oi.occurrenceId=o.occurrenceId AND oi.isCurrent=1)) "
                + "OR EXISTS (SELECT 1 FROM OccurrenceInstructorAssignments oi WHERE oi.occurrenceId=o.occurrenceId "
                + "AND oi.isCurrent=1 AND oi.instructorId=?) "
                + "OR EXISTS (SELECT 1 FROM StudentGroupMembership m WHERE m.studentId=? "
                + "AND m.groupId=tag.groupId AND m.semesterId=t.semesterId AND m.isActive=1 "
                + "AND m.startDate<=o.occurrenceDate AND (m.endDate IS NULL OR m.endDate>=o.occurrenceDate)))";
        try(Connection c=JdbcConnectionFactory.openConnection(config)) {
            c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            c.setAutoCommit(false);
            try {
                try(PreparedStatement check=c.prepareStatement(dependencyQuery)) {
                    check.setInt(1,userId); check.setInt(2,userId); check.setInt(3,userId);
                    try(ResultSet r=check.executeQuery()) {
                        if(r.next()) throw new IllegalStateException("This account is linked to future Published Sessions. Handle those Sessions before deactivating the account.");
                    }
                }
                try(PreparedStatement update=c.prepareStatement("UPDATE Users SET accountStatus='Inactive' WHERE userId=? AND userType<>'Admin' AND accountStatus='Active'")) {
                    update.setInt(1,userId);
                    if(update.executeUpdate()!=1) throw new SQLException("Active non-Admin account was not found");
                }
                c.commit();
            } catch(SQLException | RuntimeException e) {
                try { c.rollback(); } catch(SQLException rollback) { e.addSuppressed(rollback); }
                throw e;
            }
        } catch(SQLException e) { throw failure("deactivate user",e); }
    }

    /** Updates the database-managed sign-in timestamp only if the account is still active. */
    public boolean recordSuccessfulLogin(int userId, LocalDateTime loginTime) {
        try(Connection c=JdbcConnectionFactory.openConnection(config);
            PreparedStatement p=c.prepareStatement("UPDATE Users SET lastLoginAt=? WHERE userId=? AND accountStatus='Active'")) {
            p.setTimestamp(1,Timestamp.valueOf(loginTime)); p.setInt(2,userId);
            return p.executeUpdate()==1;
        } catch(SQLException e) { throw failure("record successful login",e); }
    }

    /** Checks a student membership against an actually Published timetable and its semester. */
    public boolean isAssignedToPublishedGroup(int studentId,int groupId,int semesterId) {
        String sql="SELECT TOP 1 1 FROM StudentGroupMembership m "
                + "JOIN Timetables t ON t.semesterId=m.semesterId AND t.status='Published' "
                + "WHERE m.studentId=? AND m.groupId=? AND m.semesterId=? AND m.isActive=1 "
                + "AND m.startDate<=CONVERT(date,SYSDATETIME()) "
                + "AND (m.endDate IS NULL OR m.endDate>=CONVERT(date,SYSDATETIME()))";
        try(Connection c=JdbcConnectionFactory.openConnection(config); PreparedStatement p=c.prepareStatement(sql)) {
            p.setInt(1,studentId); p.setInt(2,groupId); p.setInt(3,semesterId);
            try(ResultSet r=p.executeQuery()) { return r.next(); }
        } catch(SQLException e) { throw failure("check published timetable group access",e); }
    }

    /** Used only by the console bootstrap utility. Serializable range locking prevents parallel bootstrap races. */
    public int createInitialAdmin(String fullName,String username,String email,String encodedPasswordHash) {
        if (fullName == null || fullName.isBlank() || username == null || username.isBlank()
                || email == null || email.isBlank())
            throw new IllegalArgumentException("Username, full name, and University Email are required");
        fullName = fullName.trim();
        username = username.trim();
        email = email.trim();
        requireArgon2idHash(encodedPasswordHash);
        String sql="INSERT INTO Users (username,passwordHash,fullName,email,userType,accountStatus) VALUES (?,?,?,?,'Admin','Active')";
        try(Connection c=JdbcConnectionFactory.openConnection(config)) {
            c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            c.setAutoCommit(false);
            try {
                // A table lock is intentional here: the one-time check must also serialize when no Admin row exists.
                try(PreparedStatement check=c.prepareStatement("SELECT TOP 1 userId FROM Users WITH (TABLOCKX,HOLDLOCK) WHERE userType='Admin'" );
                    ResultSet r=check.executeQuery()) {
                    if(r.next()) throw new InitialAdminAlreadyExistsException();
                }
                try(PreparedStatement check=c.prepareStatement("SELECT TOP 1 userId FROM Users WHERE username=?")) {
                    check.setString(1,username);
                    try(ResultSet r=check.executeQuery()) {
                        if(r.next()) throw new IllegalArgumentException("An account with this username already exists");
                    }
                }
                try(PreparedStatement check=c.prepareStatement("SELECT TOP 1 userId FROM Users WHERE email=?")) {
                    check.setString(1,email);
                    try(ResultSet r=check.executeQuery()) {
                        if(r.next()) throw new IllegalArgumentException("An account with this University Email already exists");
                    }
                }
                int id;
                try(PreparedStatement p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS)) {
                    p.setString(1,username); p.setString(2,encodedPasswordHash); p.setString(3,fullName);
                    p.setString(4,email);
                    if(p.executeUpdate()!=1) throw new SQLException("Initial Admin insert did not create exactly one row");
                    try(ResultSet keys=p.getGeneratedKeys()) {
                        if(!keys.next()) throw new SQLException("Database did not return the new Admin id");
                        id=keys.getInt(1);
                    }
                }
                c.commit();
                return id;
            } catch(SQLException | RuntimeException e) {
                try { c.rollback(); } catch(SQLException rollback) { e.addSuppressed(rollback); }
                throw e;
            }
        } catch(SQLException e) { throw failure("create initial Admin",e); }
    }

    private static User mapUser(ResultSet r) throws SQLException {
        int id=r.getInt("userId");
        Timestamp created=r.getTimestamp("createdAt"), lastLogin=r.getTimestamp("lastLoginAt");
        String username=r.getString("username"), fullName=r.getString("fullName"), email=r.getString("email"), phone=r.getString("phone");
        AccountStatus status=AccountStatus.fromDatabase(r.getString("accountStatus"));
        LocalDateTime createdAt=created==null?null:created.toLocalDateTime(), lastLoginAt=lastLogin==null?null:lastLogin.toLocalDateTime();
        return switch(UserRole.fromDatabase(r.getString("userType"))) {
            case ADMIN -> new Admin(id,username,fullName,email,phone,status,createdAt,lastLoginAt);
            case DOCTOR -> new Doctor(id,username,fullName,email,phone,status,createdAt,lastLoginAt);
            case LAB_SUPERVISOR -> new LabSupervisor(id,username,fullName,email,phone,status,createdAt,lastLoginAt);
            case STUDENT -> new Student(id,username,fullName,email,phone,status,createdAt,lastLoginAt);
        };
    }

    private static void requireManageableUser(User user) {
        if(user.userId()==null) throw new IllegalArgumentException("userId is required for update");
        if(user.role()==UserRole.ADMIN) throw new IllegalArgumentException("Admin account updates are not supported by user management");
    }

    private static void requireArgon2idHash(String encodedHash) {
        if(encodedHash==null || !encodedHash.startsWith("$argon2id$v=") || encodedHash.length()>255)
            throw new IllegalArgumentException("Only an encoded Argon2id password hash may be stored");
    }
}
