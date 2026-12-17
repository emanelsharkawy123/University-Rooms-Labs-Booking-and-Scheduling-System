package com.unical.repository;
import com.unical.config.DatabaseConfig; import com.unical.model.AcademicLevel; import java.sql.SQLException; import java.util.List; import java.util.Optional;
public final class AcademicLevelRepository extends JdbcRepositorySupport {
    public AcademicLevelRepository(DatabaseConfig c) { super(c); }
    private AcademicLevel map(java.sql.ResultSet r) { try { return new AcademicLevel(r.getInt("academicLevelId"),r.getString("levelName"),r.getBoolean("isActive")); } catch(SQLException e) { throw failure("map academic level",e); } }
    public Optional<AcademicLevel> findById(int id) { return find("SELECT academicLevelId, levelName, isActive FROM AcademicLevels WHERE academicLevelId=?",id,this::map); }
    public List<AcademicLevel> findAll() { return all("SELECT academicLevelId, levelName, isActive FROM AcademicLevels",this::map); }
    public int insert(AcademicLevel a) { return insert("INSERT INTO AcademicLevels (levelName,isActive) VALUES (?,?)",p->{p.setString(1,a.levelName());p.setBoolean(2,a.active());}); }
    public void update(AcademicLevel a) { if(a.academicLevelId()==null) throw new IllegalArgumentException("academicLevelId is required for update"); execute("update academic level","UPDATE AcademicLevels SET levelName=?,isActive=? WHERE academicLevelId=?",p->{p.setString(1,a.levelName());p.setBoolean(2,a.active());p.setInt(3,a.academicLevelId());}); }
}
