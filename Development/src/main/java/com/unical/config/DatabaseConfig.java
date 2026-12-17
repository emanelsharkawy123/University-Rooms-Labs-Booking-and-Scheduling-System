package com.unical.config;

/** Local SQL Server connection using the signed-in Windows user's credentials. */
public record DatabaseConfig(String url) {

    public static DatabaseConfig localWindowsIntegrated() {
        return new DatabaseConfig("jdbc:sqlserver://localhost;databaseName=UniCalDB;"
                + "integratedSecurity=true;authenticationScheme=NativeAuthentication;"
                + "encrypt=true;trustServerCertificate=true;");
    }
}
