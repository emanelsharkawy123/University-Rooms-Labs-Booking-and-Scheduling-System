package com.unical.repository;
import com.unical.config.DatabaseConfig; import com.unical.model.Semester; import java.sql.SQLException; import java.util.List; import java.util.Optional;
public final class SemesterRepository extends JdbcRepositorySupport {
    public SemesterRepository(DatabaseConfig c) { super(c); }
    private Semester map(java.sql.ResultSet r) { try { return new Semester(r.getInt("semesterId"),r.getString("semesterName"),r.getDate("startDate").toLocalDate(),r.getDate("endDate").toLocalDate(),r.getBoolean("isActive")); } catch(SQLException e) { throw failure("map semester",e); } }
    public Optional<Semester> findById(int id) { return find("SELECT semesterId,semesterName,startDate,endDate,isActive FROM Semesters WHERE semesterId=?",id,this::map); }
    public List<Semester> findAll() { return all("SELECT semesterId,semesterName,startDate,endDate,isActive FROM Semesters",this::map); }
    public int insert(Semester s) { return insert("INSERT INTO Semesters (semesterName,startDate,endDate,isActive) VALUES (?,?,?,?)",p->{p.setString(1,s.semesterName());p.setDate(2,java.sql.Date.valueOf(s.startDate()));p.setDate(3,java.sql.Date.valueOf(s.endDate()));p.setBoolean(4,s.active());}); }
    public void update(Semester s) { if(s.semesterId()==null) throw new IllegalArgumentException("semesterId is required for update"); execute("update semester","UPDATE Semesters SET semesterName=?,startDate=?,endDate=?,isActive=? WHERE semesterId=?",p->{p.setString(1,s.semesterName());p.setDate(2,java.sql.Date.valueOf(s.startDate()));p.setDate(3,java.sql.Date.valueOf(s.endDate()));p.setBoolean(4,s.active());p.setInt(5,s.semesterId());}); }
}
