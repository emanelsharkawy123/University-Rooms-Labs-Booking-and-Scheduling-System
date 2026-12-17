package com.unical.repository;
import com.unical.config.DatabaseConfig; import com.unical.model.Course; import java.sql.SQLException; import java.util.List; import java.util.Optional;
public final class CourseRepository extends JdbcRepositorySupport {
    public CourseRepository(DatabaseConfig c) { super(c); }
    private Course map(java.sql.ResultSet r) { try { return new Course(r.getInt("courseId"),r.getString("courseCode"),r.getString("courseName"),r.getString("description"),r.getInt("departmentId"),r.getBoolean("isActive")); } catch(SQLException e) { throw failure("map course",e); } }
    private static final String Q="SELECT courseId,courseCode,courseName,description,departmentId,isActive FROM Courses";
    public Optional<Course> findById(int id) { return find(Q+" WHERE courseId=?",id,this::map); }
    public List<Course> findAll() { return all(Q,this::map); }
    public int insert(Course c) { return insert("INSERT INTO Courses (courseCode,courseName,description,departmentId,isActive) VALUES (?,?,?,?,?)",p->{p.setString(1,c.courseCode());p.setString(2,c.courseName());nullableString(p,3,c.description());p.setInt(4,c.departmentId());p.setBoolean(5,c.active());}); }
    public void update(Course c) { if(c.courseId()==null) throw new IllegalArgumentException("courseId is required for update"); execute("update course","UPDATE Courses SET courseCode=?,courseName=?,description=?,departmentId=?,isActive=? WHERE courseId=?",p->{p.setString(1,c.courseCode());p.setString(2,c.courseName());nullableString(p,3,c.description());p.setInt(4,c.departmentId());p.setBoolean(5,c.active());p.setInt(6,c.courseId());}); }
}
