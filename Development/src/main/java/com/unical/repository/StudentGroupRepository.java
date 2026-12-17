package com.unical.repository;
import com.unical.config.DatabaseConfig; import com.unical.model.StudentGroup; import java.sql.SQLException; import java.util.List; import java.util.Optional;
public final class StudentGroupRepository extends JdbcRepositorySupport {
    public StudentGroupRepository(DatabaseConfig c) { super(c); }
    private StudentGroup map(java.sql.ResultSet r) { try { return new StudentGroup(r.getInt("groupId"),r.getString("groupName"),r.getInt("expectedStudentCount"),r.getInt("departmentId"),r.getInt("academicLevelId"),r.getBoolean("isActive")); } catch(SQLException e) { throw failure("map student group",e); } }
    private static final String Q="SELECT groupId,groupName,expectedStudentCount,departmentId,academicLevelId,isActive FROM StudentGroups";
    public Optional<StudentGroup> findById(int id) { return find(Q+" WHERE groupId=?",id,this::map); }
    public List<StudentGroup> findAll() { return all(Q,this::map); }
    public int insert(StudentGroup g) { return insert("INSERT INTO StudentGroups (groupName,expectedStudentCount,departmentId,academicLevelId,isActive) VALUES (?,?,?,?,?)",p->{p.setString(1,g.groupName());p.setInt(2,g.expectedStudentCount());p.setInt(3,g.departmentId());p.setInt(4,g.academicLevelId());p.setBoolean(5,g.active());}); }
    public void update(StudentGroup g) { if(g.groupId()==null) throw new IllegalArgumentException("groupId is required for update"); execute("update student group","UPDATE StudentGroups SET groupName=?,expectedStudentCount=?,departmentId=?,academicLevelId=?,isActive=? WHERE groupId=?",p->{p.setString(1,g.groupName());p.setInt(2,g.expectedStudentCount());p.setInt(3,g.departmentId());p.setInt(4,g.academicLevelId());p.setBoolean(5,g.active());p.setInt(6,g.groupId());}); }
}
