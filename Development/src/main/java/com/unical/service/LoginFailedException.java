package com.unical.service;
public final class LoginFailedException extends RuntimeException {
    public static final String MESSAGE = "Unable to sign in. Check your credentials or contact an administrator.";
    public LoginFailedException() { super(MESSAGE); }
}
