package com.unical.service;

import com.unical.model.AccountStatus;
import com.unical.model.AuthenticationCredentials;
import com.unical.model.User;
import com.unical.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Optional;
import java.security.SecureRandom;

/** Authenticates existing accounts. It deliberately provides no registration operation. */
public final class AuthenticationService {
    private static final String DUMMY_HASH=createDummyHash();
    private final UserRepository users;
    private final PasswordHasher passwordHasher;
    public AuthenticationService(UserRepository users,PasswordHasher passwordHasher) { this.users=users; this.passwordHasher=passwordHasher; }

    public User authenticate(String email,char[] password) {
        try {
            String normalizedEmail=email==null?"":email.trim();
            Optional<AuthenticationCredentials> result=users.findCredentialsByEmail(normalizedEmail);
            if(result.isEmpty()) {
                passwordHasher.verify(DUMMY_HASH,password);
                throw new LoginFailedException();
            }
            AuthenticationCredentials credentials=result.get();
            boolean matches=passwordHasher.verify(credentials.encodedPasswordHash(),password);
            User user=credentials.user();
            if(!matches || user.accountStatus()!=AccountStatus.ACTIVE) throw new LoginFailedException();
            LocalDateTime now=LocalDateTime.now();
            if(!users.recordSuccessfulLogin(user.userId(),now)) throw new LoginFailedException();
            return user.withLastLoginAt(now);
        } finally {
            if(password!=null) Arrays.fill(password,'\0');
        }
    }

    /** Unknown emails perform the same expensive verification without a hardcoded secret. */
    private static String createDummyHash() {
        char[] randomSecret=new char[32]; SecureRandom random=new SecureRandom();
        for(int i=0;i<randomSecret.length;i++) randomSecret[i]=(char)('a'+random.nextInt(26));
        return new PasswordHasher().hash(randomSecret);
    }
}
