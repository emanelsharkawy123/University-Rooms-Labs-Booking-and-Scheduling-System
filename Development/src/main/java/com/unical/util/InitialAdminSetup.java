package com.unical.util;

import com.unical.config.DatabaseConfig;
import com.unical.repository.UserRepository;
import com.unical.repository.InitialAdminAlreadyExistsException;
import com.unical.service.PasswordHasher;
import java.io.Console;
import java.util.Arrays;

/** One-time console bootstrap. This utility is intentionally not linked from the login UI. */
public final class InitialAdminSetup {
    private InitialAdminSetup() { }

    public static void main(String[] args) {
        Console console=System.console();
        if(console==null) {
            System.err.println("Initial Admin setup requires a real console so the password can be entered without echo.");
            return;
        }
        UserRepository users;
        try {
            users=new UserRepository(DatabaseConfig.localWindowsIntegrated());
            if(users.hasAdminAccount()) {
                console.printf("An Admin account already exists; initial setup is one-time only.%n");
                return;
            }
        } catch(RuntimeException e) {
            System.err.println("Initial Admin setup could not check the database. Verify configuration and availability.");
            return;
        }
        PasswordHasher hasher;
        try { hasher=new PasswordHasher(); }
        catch(RuntimeException e) {
            System.err.println("Initial Admin setup could not initialize password hashing.");
            return;
        }
        char[] password=null, confirmation=null;
        try {
            console.printf("Initial UniCal Admin setup (one time)%n");
            String username=console.readLine("Username: ");
            String fullName=console.readLine("Real Admin full name: ");
            String email=console.readLine("University Email: ");
            password=console.readPassword("Password: ");
            confirmation=console.readPassword("Confirm password: ");
            if(fullName==null || fullName.isBlank() || username==null || username.isBlank()) {
                System.err.println("Full name and username are required."); return;
            }
            String normalizedEmail;
            try { normalizedEmail=UniversityEmail.normalizeAndValidate(email); }
            catch(IllegalArgumentException e) { System.err.println(e.getMessage()); return; }
            if(password==null || password.length==0 || !Arrays.equals(password,confirmation)) {
                System.err.println("The password entries were empty or did not match."); return;
            }
            String hash=hasher.hash(password);
            password=null; // PasswordHasher consumed and wiped this array.
            Arrays.fill(confirmation,'\0'); confirmation=null;
            int id=users.createInitialAdmin(fullName.trim(),username.trim(),normalizedEmail,hash);
            console.printf("Initial Admin account created (user id %d).%n",id);
        } catch(InitialAdminAlreadyExistsException e) {
            System.err.println("An Admin account was created by another setup process; no second Admin was created.");
        } catch(IllegalArgumentException e) {
            System.err.println(e.getMessage());
        } catch(RuntimeException e) {
            // Avoid printing exception details that could contain driver or query information.
            System.err.println("Initial Admin setup failed. Check configuration and database availability.");
        } finally {
            if(password!=null) Arrays.fill(password,'\0');
            if(confirmation!=null) Arrays.fill(confirmation,'\0');
        }
    }
}
