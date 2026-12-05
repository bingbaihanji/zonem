package com.bingbaihanji.fxgl3d.code;

import com.bingbaihanji.fxgl3d.code.config.TimingInterceptor;
import com.bingbaihanji.fxgl3d.code.service.UserService;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.bytebuddy.implementation.MethodDelegation;
import net.bytebuddy.matcher.ElementMatchers;

/**
 *
 * @author bingbaihanji
 * @date 2026-06-22 19:59:23
 * @description //TODO
 */
public class Demo {
    public static void main(String[] args) throws Exception {
        // 1. 创建 ByteBuddy 实例
        Class<?> dynamicClass = new ByteBuddy()
                // 2. 子类化目标类
                .subclass(UserService.class)
                // 3. 匹配名为 "login" 的方法
                .method(ElementMatchers.named("login"))
                // 4. 委托给 TimingInterceptor 中的匹配方法
                .intercept(MethodDelegation.to(TimingInterceptor.class))
                // 5. 生成并加载
                .make()
                .load(Demo.class.getClassLoader(), ClassLoadingStrategy.Default.INJECTION)
                .getLoaded();

        // 6. 实例化增强对象并调用
        UserService proxy = (UserService) dynamicClass.getDeclaredConstructor().newInstance();
        String token = proxy.login("admin", "secret");
        System.out.println("获得 token: " + token);
    }

}
