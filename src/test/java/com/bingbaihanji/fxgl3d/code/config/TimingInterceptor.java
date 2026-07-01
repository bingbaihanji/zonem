package com.bingbaihanji.fxgl3d.code.config;

import net.bytebuddy.implementation.bind.annotation.AllArguments;
import net.bytebuddy.implementation.bind.annotation.Origin;
import net.bytebuddy.implementation.bind.annotation.SuperCall;

import java.lang.reflect.Method;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

public class TimingInterceptor {
    // 被委托调用的方法签名需兼容：参数、返回值、throws 等可通过注解放宽
    public static String intercept(
            @Origin Method method,
            @AllArguments Object[] args,
            @SuperCall Callable<String> zuper
    ) throws Exception {
        long start = System.nanoTime();
        try {
            // 调用原方法（若是子类代理，则调用 super.login(...) ）
            return zuper.call();
        } finally {
            long duration = System.nanoTime() - start;
            System.out.println(method.getName() + " 执行耗时: " +
                    TimeUnit.NANOSECONDS.toMillis(duration) + " ms");
        }
    }
}