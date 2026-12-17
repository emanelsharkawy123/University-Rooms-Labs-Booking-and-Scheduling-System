package com.unical.service;
public final class SessionExpiredException extends SecurityException {
    public SessionExpiredException() { super("Your session has expired. Please sign in again."); }
}
