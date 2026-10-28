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
import com.sparrow.authenticator.AuthenticatorConfigReader;
import com.sparrow.authenticator.DefaultLoginUser;
import com.sparrow.authenticator.signature.jwt.JwtRSSignature;
import com.sparrow.concurrent.SparrowThreadFactory;
import com.sparrow.constant.ConfigKeyLanguage;
import com.sparrow.container.ConfigReader;
import com.sparrow.core.spi.ApplicationContext;
import com.sparrow.email.EmailSender;
import com.sparrow.exception.Asserts;
import com.sparrow.passport.domain.DomainRegistry;
import com.sparrow.passport.domain.entity.RegisteringUserEntity;
import com.sparrow.passport.domain.object.value.EmailActivateToken;
import com.sparrow.passport.domain.object.value.EmailTokenPair;
import com.sparrow.passport.protocol.dto.LoginDTO;
import com.sparrow.passport.protocol.enums.PassportError;
import com.sparrow.passport.repository.RegisteringUserRepository;
import com.sparrow.protocol.BusinessException;
import com.sparrow.protocol.ClientInformation;
import com.sparrow.protocol.LoginUser;
import com.sparrow.protocol.constant.magic.Symbol;
import com.sparrow.protocol.enums.DefaultUserCategory;
import com.sparrow.support.IpSupport;
import com.sparrow.support.web.WebConfigReader;
import com.sparrow.utility.DateTimeUtility;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Named
public class RegisteringUserService {
    private static final ExecutorService ACTIVATE_EMAIL_THREAD_POOL = new ThreadPoolExecutor(2, 4, 1, TimeUnit.MINUTES, new ArrayBlockingQueue<>(128)
            , new SparrowThreadFactory.Builder().daemon(true).namingPattern("activate-email-%d").build(), new ThreadPoolExecutor.CallerRunsPolicy());
    private static Logger logger = LoggerFactory.getLogger(RegisteringUserService.class);
    @Inject
    private Authenticator authenticatorService;
    @Inject
    private WebConfigReader webConfigReader;
    @Inject
    private EmailSender emailSender;
    @Inject
    private IpSupport ipSupport;

    private void success(Long userId, ClientInformation client,
                         DomainRegistry domainRegistry) throws BusinessException {
//        EventService eventService = domainRegistry.getEventService();
//        try {
//            OperationQueryDTO operationQuery = new OperationQueryDTO();
//            operationQuery.setUserType(UserType.Common.REGISTER.name());
//            operationQuery.setUserId(userId);
//            operationQuery.setEvent(EVENT.REGISTER);
//            operationQuery.setContent(Symbol.EMPTY);
//            operationQuery.setClient(client);
//            eventService.successfulOperation(
//                operationQuery);
//        } catch (Exception ex) {
//            throw new BusinessException(SparrowError.SYSTEM_SERVER_ERROR);
//        }
    }

    public LoginDTO registerByEmail(RegisteringUserEntity registeringUserEntity,
                                    ClientInformation client, DomainRegistry domainRegistry) throws BusinessException {
        domainRegistry.getUserLimitService().canRegister(client.getIp());
        AuthenticatorConfigReader authenticatorConfigReader = ApplicationContext.getContainer().getBean(AuthenticatorConfigReader.class);
        RegisteringUserRepository registeringUserRepository = domainRegistry.getRegisteringUserRepository();

        RegisteringUserEntity oldUser = registeringUserRepository.findByEmail(registeringUserEntity.getEmail());
        Asserts.isTrue(oldUser != null,
                PassportError.USER_EMAIL_EXIST);

        oldUser = registeringUserRepository.findByUserName(registeringUserEntity.getUserName());
        Asserts.isTrue(oldUser != null,
                PassportError.USER_NAME_EXIST);


        registeringUserEntity.register(domainRegistry);

        registeringUserRepository.saveRegisteringUser(registeringUserEntity, client);
        this.success(registeringUserEntity.getUserId(), client, domainRegistry);
        //异步发消息
        this.sendActivateEmail(registeringUserEntity, domainRegistry);

        String defaultAvatar = webConfigReader.getDefaultAvatar();
        LoginUser loginUser = DefaultLoginUser.create(
                registeringUserEntity.getUserId(),
                "",
                DefaultUserCategory.REGISTER.getIdentity(),
                registeringUserEntity.getUserName(),
                Symbol.EMPTY,
                defaultAvatar,
                client.getDeviceType(),
                client.getDeviceId(),
                this.ipSupport.toLong(client.getIp()),
                authenticatorConfigReader.getTokenAvailableDays());
        AuthenticationInfo authenticationInfo = new AuthenticationInfo() {
            @Override
            public LoginUser getUser() {
                return loginUser;
            }

            /**
             * 注意黑夜的签名算法为
             * @see JwtRSSignature#sign(LoginUser, String)
             * 该方法只接受符合rsa格式的公私钥对，如果用户传入的密码不符合rsa格式，那么需要重写signer 接口
             * 这里不应该传用户密码，如果一定要使用密码 则需要重写
             * @see com.sparrow.authenticator.Signature#sign(LoginUser, String)
             * 并覆盖默认的签名对象
             * @return
             */
            @Override
            public String getCredential() {
                return null;
                //registeringUserEntity.getPassword();
            }
        };
        String permission = this.authenticatorService.login(authenticationInfo);
        return new LoginDTO(loginUser, permission);
    }

    private void asyncSendActivateEmail(RegisteringUserEntity registeringUserEntity, DomainRegistry domainRegistry) throws BusinessException {
        String currentDate = DateTimeUtility.getFormatCurrentTime();
        EmailActivateToken emailActivateToken = EmailActivateToken
                .createToken(registeringUserEntity.getUserId(),
                        registeringUserEntity.getUserName(),
                        registeringUserEntity.getEmail(),
                        registeringUserEntity.getPassword(),
                        currentDate,
                        domainRegistry);
        String content = emailActivateToken.generateContent();

        ConfigReader configReader = ApplicationContext.getContainer().getBean(ConfigReader.class);
        String activateEmailSubject = configReader
                .getI18nValue(ConfigKeyLanguage.EMAIL_ACTIVATE_SUBJECT);
        String websiteName = configReader.getI18nValue(ConfigKeyLanguage.WEBSITE_NAME);
        emailSender.send(websiteName, registeringUserEntity.getEmail(),
                activateEmailSubject,
                content);
    }

    public void sendActivateEmail(RegisteringUserEntity registeringUserEntity,
                                  DomainRegistry domainRegistry) throws BusinessException {
        ACTIVATE_EMAIL_THREAD_POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    asyncSendActivateEmail(registeringUserEntity, domainRegistry);
                } catch (BusinessException e) {
                    logger.error("send activate email error", e);
                }
            }
        });
    }

    public void activeEmail(String token, ClientInformation client,
                            DomainRegistry domainRegistry) throws BusinessException {

        String originToken = domainRegistry.getEncryptionService().base64Decode(token);
        EmailTokenPair emailTokenPair = EmailTokenPair.parse(originToken);
        RegisteringUserEntity registeringUserEntity = domainRegistry.getRegisteringUserRepository().findByEmail(emailTokenPair.getEmail());
        EmailActivateToken emailActivateToken = EmailActivateToken.parse(emailTokenPair, registeringUserEntity.getPassword(), domainRegistry);
        emailActivateToken.isValid(registeringUserEntity.getUserName());
        registeringUserEntity.active();
        domainRegistry.getRegisteringUserRepository().saveRegisteringUser(registeringUserEntity, client);
    }
}
