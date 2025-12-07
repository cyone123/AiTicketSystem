package com.smartticket.service.impl;

import com.smartticket.context.BaseContext;
import com.smartticket.result.Result;
import com.smartticket.constant.MessageConstant;
import com.smartticket.dto.UserLoginDTO;
import com.smartticket.dto.UserRegisterDTO;
import com.smartticket.entity.User;
import com.smartticket.exception.AccountNotFoundException;
import com.smartticket.exception.InvalidPasswordException;
import com.smartticket.exception.PasswordErrorException;
import com.smartticket.mapper.UserMapper;
import com.smartticket.service.IUserService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.utils.JwtUtils;
import com.smartticket.utils.RegexUtils;
import com.smartticket.vo.UserLoginVO;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {

    @Override
    public UserLoginVO login(UserLoginDTO userLoginDTO) {
        String username = userLoginDTO.getUsername();
        String password = userLoginDTO.getPassword();
//        password = DigestUtils.md5DigestAsHex(password.getBytes());
        User user = this.query().eq("username", username).one();
        if ( user == null ) {
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }
        if (!user.getPassword().equals(password)){
            throw new PasswordErrorException(MessageConstant.PASSWORD_ERROR);
        }
        BaseContext.setCurrentId(user.getId());
        String token = JwtUtils.createJwt(user);
        return UserLoginVO.builder()
                .userId(user.getId())
                .token(token)
                .role(user.getRole())
                .username(username)
                .build();
    }

    @Override
    public void register(UserRegisterDTO userRegisterDTO){
        String username = userRegisterDTO.getUsername();
        String password = userRegisterDTO.getPassword();
        if (!RegexUtils.match(password)) {
            throw new InvalidPasswordException(MessageConstant.INVALID_PASSWORD);
        }
        this.save(new User(null, username, password, "user", LocalDateTime.now()));
    }
}
