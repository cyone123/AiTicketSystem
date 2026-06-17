package com.smartticket.service;

import com.smartticket.dto.UserLoginDTO;
import com.smartticket.dto.UserRegisterDTO;
import com.smartticket.entity.User;
import com.baomidou.mybatisplus.extension.service.IService;
import com.smartticket.vo.UserLoginVO;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
public interface IUserService extends IService<User> {

    UserLoginVO login(UserLoginDTO userLoginDTO);

    void register(UserRegisterDTO userRegisterDTO);
}
