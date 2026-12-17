package com.example.zolieapi.service;

import com.example.zolieapi.dto.response.CustomTokenResponse;
import com.example.zolieapi.security.RequestOrigin;

public interface LoginService {

    CustomTokenResponse passwordLogin(String identifier, String password, RequestOrigin origin);
}
