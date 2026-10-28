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

package com.sparrow.passport.domain.service;

import com.sparrow.authenticator.AuthenticationInfo;
import com.sparrow.authenticator.Authenticator;
import com.sparrow.authenticator.DefaultLoginUser;
import com.sparrow.authenticator.config.AuthenticatorConfig;
import com.sparrow.constant.ConfigKeyLanguage;
import com.sparrow.container.ConfigReader;
import com.sparrow.core.spi.ApplicationContext;
import com.sparrow.core.spi.JsonFactory;
import com.sparrow.exception.Asserts;
import com.sparrow.json.Json;
import com.sparrow.passport.domain.DomainRegistry;
import com.sparrow.passport.domain.entity.SecurityPrincipalEntity;
import com.sparrow.passport.domain.object.value.EmailFindPasswordToken;
import com.sparrow.passport.domain.object.value.EmailTokenPair;
import com.sparrow.passport.domain.object.value.Password;
import com.sparrow.passport.protocol.dto.LoginDTO;
import com.sparrow.passport.protocol.enums.PassportError;
import com.sparrow.passport.repository.SecurityPrincipalRepository;
import com.sparrow.protocol.BusinessException;
import com.sparrow.protocol.ClientInformation;
import com.sparrow.protocol.LoginUser;
import com.sparrow.protocol.constant.magic.Symbol;
import com.sparrow.protocol.enums.StatusRecord;
import com.sparrow.support.IpSupport;
import com.sparrow.utility.DateTimeUtility;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lombok.extern.slf4j.Slf4j;

@Named
@Slf4j
public class SecurityPrincipalService {
    private Json json = JsonFactory.getProvider();

    @Inject
    private AuthenticatorConfig authenticatorConfig;
    @Inject
    private Authenticator authenticatorService;
    @Inject
    private IpSupport ipSupport;

    public SecurityPrincipalEntity findByLoginName(String loginName,
                                                   DomainRegistry domainRegistry) throws BusinessException {
        SecurityPrincipalRepository securityPrincipalRepository = domainRegistry.getSecurityPrincipalRepository();
        SecurityPrincipalEntity securityPrincipal;


        if (loginName.contains(Symbol.AT)) {
            securityPrincipal = securityPrincipalRepository.findByEmail(loginName);
        } else {
            securityPrincipal = securityPrincipalRepository.findByName(loginName);
//            if (securityPrincipal == null) {
//                Pair<String, String> mobilePair = shortMessageService.secretMobile(loginName);
//                securityPrincipal = securityPrincipalRepository.findByMobile(mobilePair.getFirst(), mobilePair.getSecond());
//            }
        }
        Asserts.isTrue(securityPrincipal == null, PassportError.USER_NAME_NOT_EXIST);
        Asserts.isTrue(StatusRecord.DISABLE.ordinal() == securityPrincipal.getStatus(),
                PassportError.USER_DISABLED);
        return securityPrincipal;
    }

    private void addLoginEvent(Long userId, ClientInformation client,
                               DomainRegistry domainRegistry) throws BusinessException {
//        try {
//            EventService eventService = domainRegistry.getEventService();
//            OperationQueryDTO operationQuery = new OperationQueryDTO();
//            operationQuery.setUserType(UserType.Common.REGISTER.name());
//            operationQuery.setUserId(userId);
//            operationQuery.setContent(Symbol.EMPTY);
//            operationQuery.setEvent(EVENT.LOGIN);
//            operationQuery.setClient(client);
//            eventService.successfulOperation(
//                operationQuery);
//        } catch (Exception ex) {
//            log.error("login event", ex);
//            throw new BusinessException(SparrowError.SYSTEM_SERVER_ERROR, UserFieldSuffix.LOGIN);
//        }
    }

    public LoginDTO login(SecurityPrincipalEntity securityPrincipal, ClientInformation client,
                          DomainRegistry domainRegistry) throws BusinessException {
        domainRegistry.getUserLimitService().canLogin(securityPrincipal.getUserId());
        //如果配置为跳过，则不进行较验，方便测试
        if (!this.authenticatorConfig.getSkipPasswordValid()) {
            securityPrincipal.login();
        }
        domainRegistry.getSecurityPrincipalRepository().saveSecurity(securityPrincipal);
        this.addLoginEvent(securityPrincipal.getUserId(), client, domainRegistry);
        Double tokenExpireDays = securityPrincipal.getLoginParam().getTokenExpireDays();

        LoginUser loginUser = DefaultLoginUser.create(
                securityPrincipal.getUserId(),
                securityPrincipal.getTenantId().toString(),
                securityPrincipal.getCategory(),
                securityPrincipal.getUserName(),
                securityPrincipal.getNickName(),
                securityPrincipal.getAvatar(),
                client.getDeviceType(),
                client.getDeviceId(),
                this.ipSupport.toLong(client.getIp()),
                tokenExpireDays
        );
        log.info("security principle login user info {}", this.json.toString(loginUser));
        AuthenticationInfo authenticationInfo = new AuthenticationInfo() {
            @Override
            public LoginUser getUser() {
                return loginUser;
            }

            @Override
            public String getCredential() {
                return null;
            }
        };
        String permission = this.authenticatorService.login(authenticationInfo);
        return new LoginDTO(loginUser, permission);
    }

    public void sendFindPasswordToken(String email,
                                      DomainRegistry domainRegistry) throws BusinessException {
        SecurityPrincipalEntity securityPrincipal = domainRegistry.getSecurityPrincipalRepository().findByEmail(email);
        String currentDate = DateTimeUtility.getFormatCurrentTime();
        EmailFindPasswordToken emailFindPasswordToken = EmailFindPasswordToken.createToken(
                securityPrincipal.getUserId(),
                securityPrincipal.getUserName(),
                securityPrincipal.getEmail(),
                securityPrincipal.getPassword(),
                currentDate, domainRegistry);
        ConfigReader configReader = ApplicationContext.getContainer().getBean(ConfigReader.class);
        String passwordFindTokenContent = emailFindPasswordToken.generateContent();
        String emailFindPasswordSubject = configReader
                .getI18nValue(ConfigKeyLanguage.PASSWORD_EMAIL_SUBJECT);

        String websiteName = configReader.getI18nValue(ConfigKeyLanguage.WEBSITE_NAME);
        domainRegistry.getEmailSender().send(websiteName, email,
                emailFindPasswordSubject,
                passwordFindTokenContent);
    }

    public void tokenVerify(String token, DomainRegistry domainRegistry) throws BusinessException {
        EncryptionService encryptionService = domainRegistry.getEncryptionService();
        EmailTokenPair emailTokenPair = EmailTokenPair.parse(encryptionService.base64Decode(token));
        SecurityPrincipalEntity securityPrincipal = domainRegistry.getSecurityPrincipalRepository().findByEmail(emailTokenPair.getEmail());
        EmailFindPasswordToken emailFindPasswordToken = EmailFindPasswordToken.parse(emailTokenPair, securityPrincipal.getPassword(), domainRegistry);
        emailFindPasswordToken.isValid(securityPrincipal.getUserName());
    }

    public void resetPasswordByEmailToken(String token, String newPassword, DomainRegistry domainRegistry)
            throws BusinessException {
        Asserts.isTrue(token == null, PassportError.USER_PASSWORD_VALIDATE_TOKEN_ERROR);
        EncryptionService encryptionService = domainRegistry.getEncryptionService();
        EmailTokenPair emailTokenPair = EmailTokenPair.parse(encryptionService.base64Decode(token));
        SecurityPrincipalEntity securityPrincipal = domainRegistry.getSecurityPrincipalRepository().findByEmail(emailTokenPair.getEmail());
        EmailFindPasswordToken emailFindPasswordToken = EmailFindPasswordToken.parse(emailTokenPair, securityPrincipal.getPassword(), domainRegistry);
        emailFindPasswordToken.isValid(securityPrincipal.getUserName());
        Password password = new Password(newPassword);
        password.isValid();
        securityPrincipal.resetPassword(encryptionService.encryptPassword(newPassword));
        domainRegistry.getSecurityPrincipalRepository().saveSecurity(securityPrincipal);
    }

    public void modifyPassword(SecurityPrincipalEntity securityPrincipal,
                               ClientInformation client,
                               DomainRegistry domainRegistry) throws BusinessException {
        securityPrincipal.modifyPassword();
        domainRegistry.getSecurityPrincipalRepository().saveSecurity(securityPrincipal);
        this.addPasswordModifiedEvent(securityPrincipal, client, domainRegistry);
    }

    private void addPasswordModifiedEvent(SecurityPrincipalEntity securityPrincipal, ClientInformation client,
                                          DomainRegistry domainRegistry) {
//        try {
//            OperationQueryDTO operationQuery = new OperationQueryDTO();
//            operationQuery.setUserId(securityPrincipal.getUserId());
//            operationQuery.setUserType(UserType.Common.REGISTER.name());
//            operationQuery.setEvent(EVENT.MODIFY_PASSWORD);
//            operationQuery.setClient(client);
//            domainRegistry.getEventService().successfulOperation(operationQuery);
//        } catch (Exception e) {
//            log.error("modify password event error", e);
//        }
    }
}
