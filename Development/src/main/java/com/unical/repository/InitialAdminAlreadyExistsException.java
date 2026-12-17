package com.unical.repository;
public final class InitialAdminAlreadyExistsException extends RuntimeException {
    public InitialAdminAlreadyExistsException() { super("An Admin account already exists; initial setup is one-time only."); }
}
