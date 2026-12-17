package com.unical.repository;
import com.unical.config.DatabaseConfig;
import com.unical.model.Department;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class DepartmentRepository extends JdbcRepositorySupport {
    private static final String COLUMNS = "departmentId, departmentName, description, isActive";
    public DepartmentRepository(DatabaseConfig config) { super(config); }
    private Department map(java.sql.ResultSet r) { try { return new Department(r.getInt("departmentId"), r.getString("departmentName"), r.getString("description"), r.getBoolean("isActive")); } catch (SQLException e) { throw failure("map department", e); } }
    public Optional<Department> findById(int id) { return find("SELECT " + COLUMNS + " FROM Departments WHERE departmentId = ?", id, this::map); }
    public List<Department> findAll() { return all("SELECT " + COLUMNS + " FROM Departments", this::map); }
    public int insert(Department d) { return insert("INSERT INTO Departments (departmentName, description, isActive) VALUES (?, ?, ?)", p -> { p.setString(1,d.departmentName()); nullableString(p,2,d.description()); p.setBoolean(3,d.active()); }); }
    public void update(Department d) { requireId(d.departmentId()); execute("update department", "UPDATE Departments SET departmentName=?, description=?, isActive=? WHERE departmentId=?", p -> { p.setString(1,d.departmentName()); nullableString(p,2,d.description()); p.setBoolean(3,d.active()); p.setInt(4,d.departmentId()); }); }
    private static void requireId(Integer id) { if (id == null) throw new IllegalArgumentException("departmentId is required for update"); }
}
