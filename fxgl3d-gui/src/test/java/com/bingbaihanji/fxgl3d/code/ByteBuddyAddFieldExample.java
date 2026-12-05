package com.bingbaihanji.fxgl3d.code;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.DynamicType;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;

import java.lang.reflect.Field;

public class ByteBuddyAddFieldExample {
    public static void main(String[] args) throws Exception {
        // 1. 动态创建类，并添加一个私有字段 "name"
        DynamicType.Unloaded<?> dynamicType = new ByteBuddy()
                .subclass(Object.class)
                .name("MyDynamicClass")
                .defineField("name", String.class) // 添加字段，默认是 private
                .make();

        // 2. 加载类到 JVM
        Class<?> dynamicClass = dynamicType.load(
                ByteBuddyAddFieldExample.class.getClassLoader(),
                ClassLoadingStrategy.Default.WRAPPER
        ).getLoaded();

        // 3. 使用反射创建实例并操作字段
        Object instance = dynamicClass.getDeclaredConstructor().newInstance();

        // 设置字段值（因为字段是 private 的，需要 setAccessible(true)）
         Field nameField = dynamicClass.getDeclaredField("name");
        nameField.setAccessible(true);
        nameField.set(instance, "ByteBuddy");

        // 获取字段值
        String name = (String) nameField.get(instance);
        System.out.println(name); // 输出: ByteBuddy
    }
}