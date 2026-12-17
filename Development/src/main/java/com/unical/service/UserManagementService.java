package com.unical.service;

import com.unical.model.AccountStatus;
import com.unical.model.Admin;
import com.unical.model.Doctor;
import com.unical.model.LabSupervisor;
import com.unical.model.Student;
import com.unical.model.User;
import com.unical.model.UserRole;
import com.unical.repository.UserRepository;
import com.unical.util.UniversityEmail;
import java.util.List;

/** Admin-only user account operations; there is no public registration path. */
public final class UserManagementService {
    private final UserRepository users;
    private final PasswordHasher hasher;
    private final AuthorizationService authorization;
    public UserManagementService(UserRepository users,PasswordHasher hasher,AuthorizationService authorization) {
        this.users=users; this.hasher=hasher; this.authorization=authorization;
    }

    public List<User> findAll() { authorization.requireAdminForUserManagement(); return users.findAll(); }

    public int createAccount(UserRole role,String username,String fullName,String email,String phone,char[] password) {
        try {
            authorization.requireAdminForUserManagement();
            if(role==null || role==UserRole.ADMIN)
                throw new IllegalArgumentException("Only Student, Doctor, and Lab Supervisor accounts may be created here");
            String normalizedEmail = UniversityEmail.normalizeAndValidate(email);
            if (users.emailExists(normalizedEmail, null))
                throw new IllegalArgumentException("An account with this email already exists");
            String encoded=hasher.hash(password);
            User user=newUser(role,null,username,fullName,normalizedEmail,phone,AccountStatus.ACTIVE,null,null);
            return users.insert(user,encoded);
        } finally {
            if(password!=null) java.util.Arrays.fill(password,'\0');
        }
    }

    public void update(User user) {
        authorization.requireAdminForUserManagement();
        if (user.userId() == null) throw new IllegalArgumentException("userId is required for update");
        User current = users.findById(user.userId()).orElseThrow(() -> new IllegalArgumentException("User account does not exist"));
        boolean emailOmitted = user.email() == null || user.email().isBlank();
        if (emailOmitted) {
            users.update(withEmail(user, current.email()));
            return;
        }
        String normalizedEmail = UniversityEmail.normalizeAndValidate(user.email());
        if (users.emailExists(normalizedEmail, user.userId()))
            throw new IllegalArgumentException("An account with this email already exists");
        users.update(withEmail(user, normalizedEmail));
    }
    public void deactivate(int userId) { authorization.requireAdminForUserManagement(); users.deactivate(userId); }

    private static User newUser(UserRole role,Integer id,String username,String name,String email,String phone,
                                AccountStatus status,java.time.LocalDateTime created,java.time.LocalDateTime lastLogin) {
        return switch(role) {
            case ADMIN -> new Admin(id,username,name,email,phone,status,created,lastLogin);
            case DOCTOR -> new Doctor(id,username,name,email,phone,status,created,lastLogin);
            case LAB_SUPERVISOR -> new LabSupervisor(id,username,name,email,phone,status,created,lastLogin);
            case STUDENT -> new Student(id,username,name,email,phone,status,created,lastLogin);
        };
    }

    private static User withEmail(User source, String email) {
        return newUser(source.role(), source.userId(), source.username(), source.fullName(), email,
                source.phone(), source.accountStatus(), source.createdAt(), source.lastLoginAt());
    }

}
