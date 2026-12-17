package com.unical.model;

/** Narrowly scoped repository result for authentication; never use in UI or ordinary listings. */
public final class AuthenticationCredentials {
    private final User user;
    private final String encodedPasswordHash;

    public AuthenticationCredentials(User user, String encodedPasswordHash) {
        this.user = user;
        this.encodedPasswordHash = encodedPasswordHash;
    }
    public User user() { return user; }
    public String encodedPasswordHash() { return encodedPasswordHash; }
    @Override public String toString() { return "AuthenticationCredentials[user=" + user.username() + ", hash=<redacted>]"; }
}
