package com.unical.service;

import de.mkammerer.argon2.Argon2;
import de.mkammerer.argon2.Argon2Factory;
import de.mkammerer.argon2.Argon2Factory.Argon2Types;

/** Argon2id password hashing. Encoded hashes include a random salt and parameters. */
public final class PasswordHasher {
    public static final int ITERATIONS = 2;
    public static final int MEMORY_KIB = 19 * 1024;
    public static final int PARALLELISM = 1;
    private final Argon2 argon2 = Argon2Factory.create(Argon2Types.ARGON2id,16,32);

    /** Consumes and wipes the caller-provided password array. */
    public String hash(char[] password) {
        if (password == null) throw new IllegalArgumentException("Password is required");
        try { return argon2.hash(ITERATIONS,MEMORY_KIB,PARALLELISM,password); }
        finally { argon2.wipeArray(password); }
    }

    /** Consumes and wipes the caller-provided password array. */
    public boolean verify(String encodedHash,char[] password) {
        if (password == null) throw new IllegalArgumentException("Password is required");
        try { return encodedHash != null && argon2.verify(encodedHash,password); }
        finally { argon2.wipeArray(password); }
    }
}
