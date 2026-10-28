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

package com.sparrow.passport.infrastructure.persistence.data.converter;

import com.sparrow.enums.Gender;
import com.sparrow.passport.domain.entity.RegisteringUserEntity;
import com.sparrow.passport.po.User;
import com.sparrow.protocol.ClientInformation;
import com.sparrow.protocol.constant.Constant;
import com.sparrow.protocol.constant.magic.Symbol;
import com.sparrow.protocol.enums.DefaultUserCategory;
import com.sparrow.protocol.enums.StatusRecord;
import com.sparrow.support.IpSupport;

import jakarta.inject.Inject;
import jakarta.inject.Named;

@Named
public class RegisteringUserConverter {
    @Inject
    private IpSupport ipSupport;

    public RegisteringUserEntity user2RegisteringUser(User user) {
        if (user == null) {
            return null;
        }
        RegisteringUserEntity registeringUser = new RegisteringUserEntity();
        registeringUser.setEmail(user.getEmail());
        registeringUser.setMobile(user.getMobile());
        registeringUser.setUserName(user.getUserName());
        registeringUser.setUserId(user.getUserId());
        registeringUser.setPassword(user.getPassword());
        return registeringUser;
    }

    public User registeringUser2User(RegisteringUserEntity registeringUser, ClientInformation client) {
        if (registeringUser == null) {
            return null;
        }
        User user = new User();
        user.setTenantId(0L);
        user.setUserId(registeringUser.getUserId());
        user.setUserName(registeringUser.getUserName());
        user.setEmail(registeringUser.getEmail());
        user.setPassword(registeringUser.getPassword());
        user.setCategory(DefaultUserCategory.REGISTER.getIdentity());
        user.setDevice(client.getDevice());
        user.setChannel(client.getChannel());
        user.setEnglishName("");
        if (user.getChannel() == null) {
            user.setChannel(Symbol.EMPTY);
        }
        user.setDeviceModel(client.getDeviceModel());
        if (user.getDeviceModel() == null) {
            user.setDeviceModel(Symbol.EMPTY);
        }
        if (user.getHost() == null) {
            user.setHost(Symbol.EMPTY);
        }
        user.setGmtCreate(System.currentTimeMillis());
        user.setGmtModified(user.getGmtCreate());
        user.setLastLoginTime(System.currentTimeMillis());
        user.setActivate(registeringUser.getActivate());
        if (user.getActivate()) {
            user.setActivateTime(System.currentTimeMillis());
        } else {
            user.setActivateTime(0L);
        }
        user.setAvatar(Symbol.EMPTY);
        user.setGender(Gender.NULL.ordinal());
        user.setBirthday(null);
        user.setNickName(user.getUserName());
        user.setPersonalSignature(Symbol.EMPTY);
        user.setIp(this.ipSupport.toLong(client.getIp()));
        user.setStatus(StatusRecord.ENABLE);
        user.setMobile(registeringUser.getMobile());

        user.setNationality(registeringUser.getNationality());
        if (user.getNationality() == null) {
            user.setNationality(Constant.DEFAULT_NATIONALITY);
        }
        if (user.getMobile() == null) {
            user.setMobile(Symbol.EMPTY);
        }
        return user;
    }
}
