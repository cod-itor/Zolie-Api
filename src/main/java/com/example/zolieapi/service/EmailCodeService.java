package com.example.zolieapi.service;

import com.example.zolieapi.dto.response.CustomTokenResponse;
import com.example.zolieapi.dto.response.EmailCodeSentResponse;
import com.example.zolieapi.security.AuthUser;
import com.example.zolieapi.security.RequestOrigin;

public interface EmailCodeService {

    EmailCodeSentResponse requestCode(String email, String purpose, RequestOrigin origin);

    CustomTokenResponse login(String email, String code, RequestOrigin origin);

    void checkResetCode(String email, String code, RequestOrigin origin);

    void resetPassword(String email, String code, String newPassword, RequestOrigin origin);

    EmailCodeSentResponse requestVerification(AuthUser user, RequestOrigin origin);

    void confirmVerification(AuthUser user, String code, RequestOrigin origin);
}
