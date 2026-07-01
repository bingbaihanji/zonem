# Java 字节码操作之 Byte Buddy 学习笔记

## 摘要

Byte Buddy 是面向 JVM 的运行时代码生成与字节码操作库。其核心目标是在不直接书写 JVM 指令、不依赖字符串拼接源码的条件下，为 Java 程序提供类型安全、可组合、可维护的动态类型生成与类增强能力。与 JDK 动态代理相比，Byte Buddy 不局限于接口代理；与 ASM 相比，Byte Buddy 提供更高层次的领域模型与 DSL；与 Javassist 相比，Byte Buddy 更强调类型描述、方法匹配和字节码生成过程的结构化表达。

本文从 JVM 字节码增强的基本约束出发，系统整理 Byte Buddy 的架构模型、核心 API、增强策略、方法实现机制、类加载机制、Java Agent 集成、JPMS 模块访问、性能特征与工程实践。文中示例以 Byte Buddy 的稳定 API 为基础，并结合本项目中 `FxWindowFactory` 的窗口统一样式场景说明运行期插桩的关键问题。

## 目录

1. [问题背景与技术定位](#一问题背景与技术定位)
2. [Byte Buddy 架构模型](#二byte-buddy-架构模型)
3. [核心对象与工作流程](#三核心对象与工作流程)
4. [三类增强策略](#四三类增强策略)
5. [ElementMatcher 匹配体系](#五elementmatcher-匹配体系)
6. [Implementation 与方法实现](#六implementation-与方法实现)
7. [MethodDelegation 参数绑定](#七methoddelegation-参数绑定)
8. [Advice 字节码织入](#八advice-字节码织入)
9. [类加载与 ClassLoadingStrategy](#九类加载与-classloadingstrategy)
10. [Java Agent 与运行期插桩](#十java-agent-与运行期插桩)
11. [JPMS 模块系统与反射访问](#十一jpms-模块系统与反射访问)
12. [HotSwap 与重定义限制](#十二hotswap-与重定义限制)
13. [工程实践与排错方法](#十三工程实践与排错方法)
14. [与同类技术的比较](#十四与同类技术的比较)
15. [常用场景示例](#十五常用场景示例)
16. [本项目实践要点](#十六本项目实践要点)
17. [参考资料](#十七参考资料)

## 一、问题背景与技术定位

Java 源码经 `javac` 编译后形成 `.class` 文件，JVM 以类加载器为边界加载字节码并创建 `Class<?>` 元数据。常规 Java 代码在编译期确定类型结构与方法体，但框架和中间件经常需要在运行期对未知类型进行增强，例如 AOP、事务拦截、ORM 懒加载、Mock、性能监控、调用链追踪和安全审计。

运行期增强通常有三类实现路径：

| 技术路径 | 代表技术 | 特征 |
| --- | --- | --- |
| 接口代理 | JDK Proxy | 只能代理接口，调用经 `InvocationHandler` 分派。 |
| 子类代理 | CGLIB、Byte Buddy | 通过生成子类覆盖方法实现增强，无法覆盖 `final` 方法。 |
| 字节码插桩 | ASM、Byte Buddy Agent | 直接转换类字节码，可用于加载期或运行期增强。 |

Byte Buddy 位于高级 API 与底层字节码之间。它以 `TypeDescription`、`MethodDescription`、`ElementMatcher`、`Implementation` 等抽象描述类型和方法，最终仍由字节码生成器生成 JVM 可执行的 class 文件。官方文档将 Byte Buddy 定义为运行期创建和修改 Java 类的代码生成库，它不要求使用者理解 Java 字节码或 class file 格式，但允许在必要时扩展到底层字节码层级。

## 二、Byte Buddy 架构模型

Byte Buddy 的整体结构可以抽象为如下分层：

```text
业务增强需求
    |
    v
ByteBuddy DSL
    |
    +-- TypeDefinition: subclass / redefine / rebase
    +-- ElementMatcher: type / method / field / constructor matcher
    +-- Implementation: FixedValue / MethodDelegation / MethodCall / Advice
    |
    v
DynamicType.Builder
    |
    v
TypeDescription / MethodDescription / FieldDescription
    |
    v
Bytecode generation
    |
    v
DynamicType.Unloaded(byte[])
    |
    v
ClassLoadingStrategy / Instrumentation
    |
    v
Class<?> / transformed class
```

该架构体现了三个边界：

1. DSL 边界：使用者通过 Builder、Matcher 和 Implementation 描述增强意图。
2. 字节码边界：Byte Buddy 根据类型描述生成或转换 class 字节数组。
3. JVM 边界：生成字节码必须通过类加载器或 `Instrumentation` 进入 JVM。

Byte Buddy 底层使用 ASM 读取和写入 class 文件。多数场景不需要直接使用 ASM；当需要自定义极低层级字节码时，可以实现 Byte Buddy 的扩展接口或选择 `byte-buddy-dep` 暴露 ASM 依赖。

## 三、核心对象与工作流程

### 3.1 核心对象

| 对象 | 作用 |
| --- | --- |
| `ByteBuddy` | 入口配置对象，定义命名策略、校验策略、class file 版本等。 |
| `DynamicType.Builder` | 类型构建器，用于声明父类、接口、字段、方法和拦截规则。 |
| `ElementMatcher` | 元素匹配器，用于选择类、方法、字段或构造器。 |
| `Implementation` | 方法实现策略，例如固定返回值、委托、调用指定方法、字段访问。 |
| `AsmVisitorWrapper` | ASM visitor 包装器，`Advice` 属于该体系，常通过 `.visit(...)` 使用。 |
| `DynamicType.Unloaded` | 尚未加载的动态类型，包含生成后的 class 字节码。 |
| `ClassLoadingStrategy` | 将 `DynamicType.Unloaded` 加载为 `Class<?>` 的策略。 |
| `AgentBuilder` | 面向 Java Agent 的转换规则构建器，用于加载期或运行期类转换。 |

### 3.2 基本流程

```java
Class<?> dynamicType = new ByteBuddy()
        .subclass(Object.class)
        .name("com.example.GeneratedType")
        .method(ElementMatchers.named("toString"))
        .intercept(FixedValue.value("generated"))
        .make()
        .load(getClass().getClassLoader())
        .getLoaded();
```

该流程可拆分为五步：

1. 创建 `ByteBuddy` 入口对象。
2. 选择类型增强策略，例如 `subclass`、`redefine` 或 `rebase`。
3. 通过 `ElementMatcher` 选择成员。
4. 为匹配结果指定实现或字节码访问器。
5. 生成字节码并加载到目标类加载器。

## 四、三类增强策略

Byte Buddy 提供 `subclass`、`redefine`、`rebase` 三类基础策略。三者语义不同，适用场景也不同。

### 4.1 subclass

`subclass` 创建目标类型的子类，不修改原始类型。

```text
UserService
    ^
    |
UserService$ByteBuddy
```

特点：

- 不需要 Java Agent。
- 不修改原始类。
- 可覆盖非 `final`、非 `private` 的可继承方法。
- 无法增强构造器本身，也无法覆盖 `final` 类或 `final` 方法。
- 常用于 AOP、Mock、动态接口实现、运行时适配器。

### 4.2 redefine

`redefine` 以新的定义替换目标类的字节码。对已经加载的类使用时，必须依赖 `Instrumentation` 和 JVM HotSwap 能力。

特点：

- 目标是原类本身，而非子类。
- 对已加载类进行重定义时，通常不得改变类结构，即不能新增或删除字段、方法、构造器、接口和父类。
- 原方法体会被新方法体替换，不自动保留原实现。
- 适合 HotSwap、有限热修复、方法体替换。

### 4.3 rebase

`rebase` 将原方法复制为一个新的私有方法，再以新方法替换原方法入口，从而保留原实现。

```text
原始类:
  login()

rebase 后:
  login()              // 新入口
  login$original$...() // 原实现副本
```

特点：

- 可以保留原始实现，适合环绕增强。
- 可能引入额外方法，因此对已经加载类的 HotSwap 不总是可用。
- 在类加载前转换或构建新类型时更适合使用。

### 4.4 策略对比

| 维度 | subclass | redefine | rebase |
| --- | --- | --- | --- |
| 是否修改原类 | 否 | 是 | 是 |
| 是否保留原实现 | 通过 `super` 调用 | 否 | 是 |
| 是否需要 Agent | 否 | 已加载类需要 | 已加载类通常需要 |
| 是否可改变类结构 | 新子类可以 | 已加载类通常不可以 | 已加载类通常不可以 |
| 典型场景 | 代理、Mock、适配器 | 热替换、方法体替换 | 加载期增强、环绕插桩 |

## 五、ElementMatcher 匹配体系

`ElementMatcher` 是 Byte Buddy 的选择机制。类型、方法、字段和构造器均可通过 matcher 表达筛选条件。

常用静态导入：

```java
import static net.bytebuddy.matcher.ElementMatchers.*;
```

### 5.1 类型匹配

```java
named("com.example.UserService")
nameStartsWith("com.example.")
nameEndsWith("Service")
isAnnotatedWith(Component.class)
hasSuperType(named("javafx.stage.Window"))
not(isInterface())
```

### 5.2 方法匹配

```java
named("login")
nameStartsWith("get")
returns(String.class)
takesArguments(2)
takesArgument(0, String.class)
isPublic()
isStatic()
isConstructor()
isAnnotatedWith(Transactional.class)
```

### 5.3 组合匹配

```java
named("login").and(isPublic()).and(takesArguments(String.class))
named("show").or(named("showAndWait"))
not(isSynthetic())
```

生产环境中应使用尽可能窄的 matcher。过宽的匹配规则会造成性能损耗、误增强以及类加载循环风险。

## 六、Implementation 与方法实现

`Implementation` 描述匹配方法的实现方式。常见实现如下。

### 6.1 FixedValue

返回固定值。

```java
.method(named("toString"))
.intercept(FixedValue.value("hello"))
```

返回值必须能赋给目标方法返回类型，否则构建阶段会失败。

### 6.2 StubMethod

生成空实现。返回值类型为引用类型时返回 `null`，基本类型返回默认值，`void` 方法直接返回。

```java
.method(named("close"))
.intercept(StubMethod.INSTANCE)
```

### 6.3 SuperMethodCall

调用父类方法。

```java
.method(named("run"))
.intercept(SuperMethodCall.INSTANCE)
```

该实现要求目标方法存在可调用的父类实现。接口默认方法、抽象方法和构造器场景需要分别判断。

### 6.4 MethodCall

调用指定方法、构造器或字段访问逻辑。

```java
.defineConstructor(Visibility.PUBLIC)
.intercept(MethodCall.invoke(Object.class.getConstructor()))
```

`MethodCall` 常用于生成构造器、桥接方法或把一个方法调用重定向到明确的目标方法。

### 6.5 MethodDelegation

将方法调用委托给普通 Java 对象或静态方法。

```java
.method(named("login"))
.intercept(MethodDelegation.to(LoginInterceptor.class))
```

委托方法的参数通过注解绑定，例如 `@Origin`、`@AllArguments`、`@SuperCall`。该方式表达能力强，但会引入一次方法分派和参数绑定成本。

### 6.6 FieldAccessor

为字段生成 getter 或 setter。

```java
.defineField("name", String.class, Visibility.PRIVATE)
.defineMethod("getName", String.class, Visibility.PUBLIC)
.intercept(FieldAccessor.ofField("name"))
.defineMethod("setName", void.class, Visibility.PUBLIC)
.withParameter(String.class)
.intercept(FieldAccessor.ofField("name"))
```

### 6.7 ExceptionMethod

生成始终抛出指定异常的方法。

```java
.method(named("unsupported"))
.intercept(ExceptionMethod.throwing(UnsupportedOperationException.class))
```

### 6.8 Advice 不是普通 Implementation

`Advice` 的常见用法不是 `.intercept(Advice.to(...))`，而是通过 `.visit(...)` 将 advice 织入到匹配方法：

```java
builder.visit(Advice.to(LogAdvice.class).on(named("login")));
```

在 `AgentBuilder` 中也通常写作：

```java
new AgentBuilder.Default()
        .type(nameStartsWith("com.example"))
        .transform((builder, type, loader, module, domain) ->
                builder.visit(Advice.to(LogAdvice.class).on(named("login"))))
        .installOn(instrumentation);
```

本项目的 `WindowShowAdvice` 即采用该模式。

## 七、MethodDelegation 参数绑定

`MethodDelegation` 将目标方法调用分派到拦截方法。拦截方法可以是静态方法，也可以是实例方法。Byte Buddy 根据参数注解和方法签名完成绑定。

常用注解如下：

| 注解 | 语义 |
| --- | --- |
| `@Origin` | 注入原方法、构造器、类型或描述信息。 |
| `@This` | 注入当前代理对象。 |
| `@AllArguments` | 注入全部参数数组。 |
| `@Argument(n)` | 注入第 `n` 个参数。 |
| `@SuperCall` | 注入可调用原实现的 `Callable` 或 `Runnable`。 |
| `@Super` | 注入父类代理对象。 |
| `@FieldValue` | 注入字段值。 |
| `@RuntimeType` | 放宽编译期类型约束，由 Byte Buddy 插入运行期转换。 |
| `@Empty` | 注入对应类型的默认空值。 |
| `@DefaultCall` | 调用接口默认方法。 |
| `@Morph` | 使用自定义函数式接口封装原方法调用。 |

示例：

```java
public final class TimingInterceptor {
    @RuntimeType
    public static Object intercept(@Origin Method method,
                                   @AllArguments Object[] args,
                                   @SuperCall Callable<?> original) throws Exception {
        long start = System.nanoTime();
        try {
            return original.call();
        } finally {
            long elapsed = System.nanoTime() - start;
            System.out.println(method + " took " + elapsed + " ns");
        }
    }
}
```

使用原则：

- 需要调用原方法时使用 `@SuperCall`。
- 只记录入参或元数据时避免 `@SuperCall`，以减少代理对象创建。
- `@RuntimeType` 增强灵活性，但会引入运行期类型检查，应避免滥用。
- 委托方法解析失败通常由签名不兼容、返回值不可赋值、缺少可调用父方法等原因导致。

## 八、Advice 字节码织入

`Advice` 用于在目标方法入口和出口插入代码。它不通过普通委托分派执行，而是在字节码层面把 advice 逻辑内联到目标方法附近，因此适合监控、统计、轻量级上下文传递等高频场景。

### 8.1 基本结构

```java
public final class LogAdvice {
    @Advice.OnMethodEnter
    static long enter(@Advice.Origin Method method) {
        System.out.println("enter " + method);
        return System.nanoTime();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class)
    static void exit(@Advice.Enter long start,
                     @Advice.Thrown Throwable thrown) {
        long elapsed = System.nanoTime() - start;
        if (thrown != null) {
            System.out.println("failed in " + elapsed + " ns");
        }
    }
}
```

应用方式：

```java
builder.visit(Advice.to(LogAdvice.class).on(named("login")));
```

### 8.2 常用绑定

| 绑定 | 语义 |
| --- | --- |
| `@Advice.Origin` | 注入方法、构造器、类型或字符串模板。 |
| `@Advice.This` | 注入当前实例，静态方法不可用。 |
| `@Advice.Argument` | 读取或修改指定参数。 |
| `@Advice.AllArguments` | 读取全部参数。 |
| `@Advice.Return` | 读取或修改返回值，仅出口 advice 可用。 |
| `@Advice.Thrown` | 读取或修改异常，仅出口 advice 可用。 |
| `@Advice.Enter` | 接收入口 advice 的返回值。 |
| `@Advice.Local` | 在入口和出口之间保存本地状态。 |

### 8.3 修改参数

```java
public final class NormalizeArgumentAdvice {
    @Advice.OnMethodEnter
    static void enter(@Advice.Argument(value = 0, readOnly = false) String name) {
        name = name == null ? "" : name.trim();
    }
}
```

### 8.4 修改返回值

```java
public final class ReturnAdvice {
    @Advice.OnMethodExit
    static void exit(@Advice.Return(readOnly = false) String result) {
        result = "[proxy]" + result;
    }
}
```

### 8.5 异常处理

```java
public final class ExceptionAdvice {
    @Advice.OnMethodExit(onThrowable = Throwable.class)
    static void exit(@Advice.Thrown Throwable thrown) {
        if (thrown != null) {
            System.out.println(thrown.getMessage());
        }
    }
}
```

### 8.6 Advice 的约束

- Advice 代码会被复制或内联到目标方法上下文中，应保持逻辑短小。
- Advice 对构造器、静态初始化块和异常控制流有额外限制。
- Advice 需要正确处理返回类型、异常类型和参数可写性。
- 对已加载类进行 retransformation 时，Advice 不应引入 JVM 不允许的类结构变化。

## 九、类加载与 ClassLoadingStrategy

Byte Buddy 生成的字节码必须进入 JVM 才能执行。类加载策略决定生成类与目标类加载器之间的关系。

| 策略 | 说明 |
| --- | --- |
| `ClassLoadingStrategy.Default.INJECTION` | 将类注入既有类加载器，常用于普通动态类型生成。 |
| `ClassLoadingStrategy.Default.WRAPPER` | 创建包装类加载器加载动态类型，隔离性较强。 |
| `ClassLoadingStrategy.Default.CHILD_FIRST` | 创建 child-first 类加载器，子加载器优先查找。 |
| `ClassLoadingStrategy.UsingLookup` | 基于 `MethodHandles.Lookup` 注入类，适合 Java 9+ 模块环境。 |
| `ClassReloadingStrategy` | 通过 `Instrumentation` 重定义或重转换已加载类。 |
| `ClassInjector.UsingUnsafe` / bootstrap injection | 向 bootstrap 或特定加载器注入辅助类，Agent 场景常见。 |

使用原则：

- 动态代理类通常使用 `INJECTION` 或 `WRAPPER`。
- 需要访问同包可见成员时，应谨慎选择类名和加载器。
- Java 9+ 模块环境下，优先考虑 `UsingLookup` 或显式打开模块。
- Agent 插桩若生成辅助类型，应避免类加载器泄漏。

## 十、Java Agent 与运行期插桩

Java Agent 通过 `java.lang.instrument.Instrumentation` 接入 JVM 类加载过程。Agent 有两种入口：

```java
public static void premain(String args, Instrumentation inst)
```

`premain` 在应用 `main` 方法之前执行，适合启动时插桩。

```java
public static void agentmain(String args, Instrumentation inst)
```

`agentmain` 由 Attach API 在运行期加载，适合诊断工具和动态增强。

### 10.1 AgentBuilder 基本形式

```java
public final class DemoAgent {
    public static void premain(String args, Instrumentation inst) {
        new AgentBuilder.Default()
                .ignore(nameStartsWith("net.bytebuddy.")
                        .or(nameStartsWith("java."))
                        .or(nameStartsWith("sun.")))
                .type(nameStartsWith("com.example"))
                .transform((builder, type, loader, module, domain) ->
                        builder.visit(Advice.to(LogAdvice.class).on(named("login"))))
                .installOn(inst);
    }
}
```

### 10.2 自附加

`ByteBuddyAgent.install()` 可在应用内部动态安装 agent 并返回 `Instrumentation`：

```java
Instrumentation inst = ByteBuddyAgent.install();
```

该方式依赖 JVM Attach 能力。部分运行环境会禁止动态 attach，较新的 JDK 也会对动态 agent 加载输出警告。生产环境更推荐显式使用 `-javaagent`。

### 10.3 重转换已加载类

```java
new AgentBuilder.Default()
        .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
        .type(named("com.example.UserService"))
        .transform((builder, type, loader, module, domain) ->
                builder.visit(Advice.to(LogAdvice.class).on(named("login"))))
        .installOn(inst);
```

`RETRANSFORMATION` 允许对已加载类重新转换，但仍受 JVM 类结构变更限制。

## 十一、JPMS 模块系统与反射访问

Java 9 引入 JPMS 后，类可见性不再只由 classpath 和访问修饰符决定。即使类存在于运行时，未导出的包也可能阻止反射访问或 advice 访问。

常见问题包括：

- `Class.forName` 成功，但 `Method.invoke` 因模块未导出或未打开而失败。
- Advice 被织入 JDK 或 JavaFX 模块内时，目标模块无法读取应用模块。
- 访问 `com.sun.*` 内部包时，未配置 `--add-opens` 或 `Instrumentation.redefineModule`。

Agent 中可通过 `Instrumentation.redefineModule` 动态增加模块关系：

```java
inst.redefineModule(
        targetModule,
        Set.of(ourModule),              // extraReads
        Map.of("pkg.internal", Set.of(ourModule)), // extraExports
        Map.of("pkg.internal", Set.of(ourModule)), // extraOpens
        Set.of(),
        Map.of()
);
```

本项目中，JavaFX 窗口样式增强需要读取 `javafx.graphics` 模块中的 `com.sun.javafx.stage`、`com.sun.javafx.tk`、`com.sun.javafx.tk.quantum` 和 `com.sun.glass.ui` 内部包，因此必须显式打开这些包，或者在启动参数中增加等价的 `--add-opens`。

## 十二、HotSwap 与重定义限制

JVM HotSwap 的能力有限。对已加载类进行 redefine 或 retransform 时，通常只能修改方法体，不能改变类结构。典型限制包括：

- 不能新增或删除字段。
- 不能新增或删除方法。
- 不能改变父类。
- 不能改变接口集合。
- 不能改变方法签名。

因此，以下操作对未加载类或新生成类是可行的，但对已加载类 HotSwap 通常不可行：

```java
.defineField("newField", String.class, Visibility.PRIVATE)
.defineMethod("newMethod", void.class, Visibility.PUBLIC)
.implement(NewInterface.class)
```

对于已加载类增强，应优先选择 Advice 修改既有方法体，或在类加载前完成 rebase/redefine。

## 十三、工程实践与排错方法

### 13.1 Matcher 应精确

生产环境中不应对大范围类型使用宽泛 matcher。例如：

```java
// 风险较高
.type(any())

// 更合理
.type(nameStartsWith("com.example.service."))
```

对于 JavaFX、Swing、Servlet 容器等框架，应明确排除内部弹窗、临时窗口、代理类、合成类和 Byte Buddy 自身类。

### 13.2 避免类加载循环

Agent 插桩期间应避免增强以下类型：

- `net.bytebuddy.*`
- agent 自身包
- JDK 核心类，除非明确需要
- 日志框架核心类，除非能处理递归调用

### 13.3 处理类加载器泄漏

动态生成类如果缓存不当，容易持有应用类加载器，导致容器重载或插件卸载失败。缓存代理类时应使用 `TypeCache`，并以类加载器为作用域。

### 13.4 导出字节码

排查生成结果时可保存 class 文件：

```java
DynamicType.Unloaded<?> unloaded = builder.make();
unloaded.saveIn(new File("D:/bytebuddy-dump"));
```

随后可使用：

```shell
javap -c -p Generated.class
```

### 13.5 增加 Agent 监听器

`AgentBuilder.Listener` 可用于记录转换成功、失败、忽略和错误信息。

```java
.with(AgentBuilder.Listener.StreamWriting.toSystemError().withTransformationsOnly())
```

### 13.6 记录原生或反射失败

字节码增强经常失败于边界条件，而不是 Byte Buddy API 本身。例如：

- 类未被 matcher 命中。
- 类已加载但未启用 retransformation。
- JPMS 模块未打开。
- 目标方法是 `final`、`private` 或签名不匹配。
- 反射访问内部 API 被拒绝。
- 目标平台原生 API 返回失败码。

日志应记录匹配结果、类加载器、模块名、原始异常和关键句柄值。

## 十四、与同类技术的比较

| 维度 | Byte Buddy | ASM | Javassist | CGLIB | JDK Proxy |
| --- | --- | --- | --- | --- | --- |
| 抽象层级 | 高 | 低 | 中 | 中 | 高 |
| 是否要求理解字节码 | 通常不需要 | 需要 | 通常不需要 | 通常不需要 | 不需要 |
| 是否支持任意类生成 | 支持 | 支持 | 支持 | 主要支持子类代理 | 不支持 |
| 是否支持接口代理 | 支持 | 支持 | 支持 | 支持 | 支持 |
| 是否支持非接口类代理 | 支持 | 支持 | 支持 | 支持 | 不支持 |
| Agent 支持 | 强 | 需自行封装 | 可用 | 非核心场景 | 不适用 |
| Java 9+ 模块环境 | 支持较好 | 取决于使用者 | 取决于使用者 | 较弱 | 受接口边界限制 |
| 典型场景 | 框架、Agent、Mock、代理 | 底层字节码工具 | 源码表达式增强 | 历史 AOP 代理 | 接口代理 |

Byte Buddy 不替代 ASM 的底层能力，而是在大多数工程场景中提供更稳定的上层模型。需要逐条操纵字节码指令时，ASM 仍然是更直接的选择。

## 十五、常用场景示例

### 15.1 动态实现接口

```java
public interface UserService {
    String login(String user);
}

Class<? extends UserService> type = new ByteBuddy()
        .subclass(Object.class)
        .implement(UserService.class)
        .method(named("login"))
        .intercept(FixedValue.value("success"))
        .make()
        .load(getClass().getClassLoader())
        .getLoaded();

UserService service = type.getDeclaredConstructor().newInstance();
```

### 15.2 子类代理并调用原方法

```java
public class UserService {
    public String login(String user) {
        return "ok:" + user;
    }
}

Class<? extends UserService> type = new ByteBuddy()
        .subclass(UserService.class)
        .method(named("login"))
        .intercept(MethodDelegation.to(LoginInterceptor.class))
        .make()
        .load(UserService.class.getClassLoader())
        .getLoaded();
```

```java
public final class LoginInterceptor {
    @RuntimeType
    public static Object intercept(@Origin Method method,
                                   @AllArguments Object[] args,
                                   @SuperCall Callable<?> original) throws Exception {
        return original.call();
    }
}
```

### 15.3 使用 Advice 做监控

```java
public final class TimingAdvice {
    @Advice.OnMethodEnter
    static long enter() {
        return System.nanoTime();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class)
    static void exit(@Advice.Enter long start,
                     @Advice.Origin Method method) {
        System.out.println(method + " took " + (System.nanoTime() - start));
    }
}
```

```java
new AgentBuilder.Default()
        .type(nameStartsWith("com.example"))
        .transform((builder, type, loader, module, domain) ->
                builder.visit(Advice.to(TimingAdvice.class).on(isMethod())))
        .installOn(instrumentation);
```

### 15.4 动态字段与访问器

```java
Class<?> type = new ByteBuddy()
        .subclass(Object.class)
        .defineField("name", String.class, Visibility.PRIVATE)
        .defineMethod("getName", String.class, Visibility.PUBLIC)
        .intercept(FieldAccessor.ofField("name"))
        .defineMethod("setName", void.class, Visibility.PUBLIC)
        .withParameter(String.class)
        .intercept(FieldAccessor.ofField("name"))
        .make()
        .load(getClass().getClassLoader())
        .getLoaded();
```

### 15.5 热替换方法体

```java
Instrumentation inst = ByteBuddyAgent.install();

new ByteBuddy()
        .redefine(UserService.class)
        .method(named("login"))
        .intercept(FixedValue.value("redefined"))
        .make()
        .load(UserService.class.getClassLoader(),
                ClassReloadingStrategy.fromInstalledAgent());
```

该示例只能替换既有方法体，不应同时新增字段或方法。

## 十六、本项目实践要点

本项目中的 `FxWindowFactory` 使用 Byte Buddy 对 JavaFX `Window` 显示流程进行增强。核心流程如下：

1. 在 `Application.start` 中调用 `FxWindowFactory.register()`。
2. 通过 `ByteBuddyAgent.install()` 获取 `Instrumentation`。
3. 使用 `AgentBuilder` 匹配 `javafx.stage.Window` 的子类型。
4. 通过 `Advice.to(WindowShowAdvice.class).on(named("show").or(named("showAndWait")))` 在窗口显示后回调样式应用逻辑。
5. 对已加载类启用 `RETRANSFORMATION`，使已经加载的 JavaFX 类也可被增强。
6. 使用 `Instrumentation.redefineModule` 打开 JavaFX 内部包，以便获取原生窗口句柄。
7. 限制样式应用范围，仅处理 `Stage`，避免污染 `ContextMenu`、右键菜单、ComboBox 弹窗等 JavaFX popup window。

该场景说明了运行期增强的四个关键约束：

- 插桩时机必须早于目标行为，或启用 retransformation。
- Advice 注入点必须匹配真实执行的方法。
- JPMS 模块访问需要单独处理。
- 全局匹配必须设置业务边界，避免误增强框架内部临时对象。

## 十七、参考资料

- Byte Buddy 官方网站: <https://bytebuddy.net/>
- Byte Buddy GitHub README: <https://github.com/raphw/byte-buddy>
- Byte Buddy Tutorial: <https://bytebuddy.net/#/tutorial>
- Byte Buddy Javadoc: <https://bytebuddy.net/#/javadoc>
- Java Instrumentation API: <https://docs.oracle.com/javase/8/docs/api/java/lang/instrument/package-summary.html>
- Java Virtual Machine Specification, Class File Format: <https://docs.oracle.com/javase/specs/>
