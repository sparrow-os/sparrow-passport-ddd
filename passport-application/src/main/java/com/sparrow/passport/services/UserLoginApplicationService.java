/*
Licensed to the Apache Software Foundation (ASF) under one or more
contributor license agreements.  See the NOTICE file distributed with
this work for additional information regarding copyright ownership.
The ASF licenses this file to You under the Apache License, Version 2.0
(the "License"); you may not use this file except in compliance with
the License.  You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
*/

package com.sparrow.passport.services;

import com.sparrow.authenticator.AuthenticationInfo;
import com.sparrow.authenticator.Authenticator;
import com.sparrow.authenticator.AuthenticatorConfigReader;
import com.sparrow.authenticator.DefaultLoginUser;
import com.sparrow.constant.ConfigKeyLanguage;
import com.sparrow.container.ConfigReader;
import com.sparrow.container.Container;
import com.sparrow.core.spi.ApplicationContext;
import com.sparrow.passport.api.UserLoginService;
import com.sparrow.passport.domain.DomainRegistry;
import com.sparrow.passport.domain.entity.SecurityPrincipalEntity;
import com.sparrow.passport.domain.object.value.Login;
import com.sparrow.passport.domain.service.SecurityPrincipalService;
import com.sparrow.passport.protocol.dto.LoginDTO;
import com.sparrow.passport.protocol.query.login.LoginQuery;
import com.sparrow.protocol.BusinessException;
import com.sparrow.protocol.ClientInformation;
import com.sparrow.protocol.LoginUser;
import com.sparrow.protocol.enums.DefaultUserCategory;
import com.sparrow.support.IpSupport;
import com.sparrow.support.web.WebConfigReader;
import jakarta.inject.Inject;
import jakarta.inject.Named;


@Named
public class UserLoginApplicationService implements UserLoginService {

    @Inject
    private DomainRegistry domainRegistry;

    @Inject
    private Authenticator authenticator;
    @Inject
    private IpSupport ipSupport;

    @Override
    public LoginDTO login(LoginQuery login, ClientInformation client) throws BusinessException {
        SecurityPrincipalService securityPrincipalService = this.domainRegistry.getSecurityPrincipalService();
        SecurityPrincipalEntity securityPrincipal = securityPrincipalService.findByLoginName(login.getUserName(), domainRegistry);
        String encryptLoginPassword = this.domainRegistry.getEncryptionService().encryptPassword(login.getPassword());
        AuthenticatorConfigReader authenticatorConfigReader = ApplicationContext.getContainer().getBean(AuthenticatorConfigReader.class);
        Double rememberMeDays = authenticatorConfigReader.getRememberMeDays();
        securityPrincipal.setLoginParam(new Login(login.getPassword(), encryptLoginPassword, login.getRemember(), rememberMeDays));
        return securityPrincipalService.login(securityPrincipal, client, this.domainRegistry);
    }

    public LoginDTO getVisitor(ClientInformation client) throws BusinessException {
        Container container = ApplicationContext.getContainer();
        Long visitorId = this.domainRegistry.getVisitorRepository().getVisitorId();
        WebConfigReader webConfigReader = container.getBean(WebConfigReader.class);
        AuthenticatorConfigReader authenticatorConfigReader = container.getBean(AuthenticatorConfigReader.class);
        ConfigReader configReader = ApplicationContext.getContainer().getBean(ConfigReader.class);
        String visitorName = configReader.getI18nValue(ConfigKeyLanguage.USER_VISITOR_NAME, "", "Visitor") + ":" + visitorId;
        String avatar = webConfigReader.getDefaultAvatar();
        LoginUser loginUser = DefaultLoginUser.create(visitorId, "",
                DefaultUserCategory.VISITOR.getIdentity(),
                visitorName,
                visitorName,
                avatar,
                client.getDeviceType(),
                client.getDeviceId(),
                this.ipSupport.toLong(client.getIp()),
                authenticatorConfigReader.getTokenAvailableDays());
        String permission = this.authenticator.login(new AuthenticationInfo() {
            @Override
            public LoginUser getUser() {
                return loginUser;
            }

            @Override
            public String getCredential() {
                return "";
            }
        });
        return new LoginDTO(loginUser, permission);
    }
}
