# fxgl3d 分层模块化重构实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 把单模块 fxgl3d 重构为 8 模块 Maven 分层架构（foundation / algorithm / api / draw-opengl / core / analysis / gui / boot），core 零 JavaFX、零 LWJGL，抽象契约全部为 Java。

**进度:** M0–M9 已完成；最终 HEAD 见仓库提交记录。全量 `mvn clean package`、`mvn test`、`scripts/check-architecture.sh` 与 20 秒启动冒烟均通过。

**Architecture:** 绞杀者式迁移：先把现有代码整体放进 `fxgl3d-boot`，再按阶段把 foundation、algorithm、api、draw-opengl、analysis、core、gui 依次迁出，boot 最终只保留入口、装配与打包。M1–M9 因共享 pom/导入而顺序执行；并行只用于探索、审查，以及计划中明确标注为互不相交的文件组。

**Tech Stack:** Kotlin 2.3.0 / Java 17 / JavaFX 17.0.6 / LWJGL 3.3.6 / OpenGLFX-LWJGL 4.2.3 / JOML 1.10.5 / Maven 3.9.9。

**执行约定：**
- 分支：`refactor/layered-modular-architecture`（Task 1 创建）。
- 每个阶段结束必须 `mvn -q -DskipTests compile` 或 `package` 通过。
- 不新增测试类；现有测试随模块迁移，`mvn test` 必须继续通过。
- 每阶段提交一次，提交说明用中文、无 `feat:`/`fix:` 等前缀、不出现 Claude 字样。
- M4/M5/M7/M8 结束后由用户人工启动冒烟；执行代理负责编译与打包。
- 任何阶段发现循环依赖或边界越界，立即停下来调整归属，不硬编码绕过。

---

## Task 0: 基线（已完成）

**Files:** 无修改。

- [x] **Step 1: 记录构建基线**

Run: `mvn -q -DskipTests package`
Result: exit code 0（2026-12-05）。

- [ ] **Step 2: 用户人工启动基线**

Run: `java -jar bin/fxgl3d-1.0-SNAPSHOT.jar`
Expected: 主窗口正常出现，可加载一个模型。此步骤由用户人工确认；执行代理不重复启动 GUI。

---

## Task 1: 多模块骨架 + boot 临时单体

**Files:**
- Move: `src/` → `fxgl3d-boot/src/`
- Move: `pom.xml` → `fxgl3d-boot/pom.xml`
- Create: `pom.xml`（根 parent）
- Modify: `fxgl3d-boot/pom.xml`
- Modify: `.gitignore`（确认 `target/`、`bin/` 已忽略；模块目录无需额外规则）

- [ ] **Step 1: 创建分支**

```bash
git checkout -b refactor/layered-modular-architecture
```

- [ ] **Step 2: 移动现有源码与 pom**

```bash
mkdir -p fxgl3d-boot
git mv src fxgl3d-boot/src
git mv pom.xml fxgl3d-boot/pom.xml
```

- [ ] **Step 3: 写根 parent pom**

创建 `pom.xml`：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <groupId>com.bingbaihanji</groupId>
    <artifactId>fxgl3d-parent</artifactId>
    <version>1.0-SNAPSHOT</version>
    <packaging>pom</packaging>

    <modules>
        <module>fxgl3d-boot</module>
    </modules>

    <properties>
        <maven.compiler.release>17</maven.compiler.release>
        <java.version>17</java.version>
        <javafx.version>17.0.6</javafx.version>
        <junit.version>5.10.1</junit.version>
        <kotlin.version>2.3.0</kotlin.version>
        <kotlin.compiler.jvmTarget>17</kotlin.compiler.jvmTarget>
        <kotlin.code.style>official</kotlin.code.style>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <project.reporting.outputEncoding>UTF-8</project.reporting.outputEncoding>
    </properties>

    <build>
        <pluginManagement>
            <plugins>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-compiler-plugin</artifactId>
                    <version>3.14.1</version>
                    <configuration>
                        <release>${maven.compiler.release}</release>
                    </configuration>
                </plugin>
                <plugin>
                    <groupId>org.jetbrains.kotlin</groupId>
                    <artifactId>kotlin-maven-plugin</artifactId>
                    <version>${kotlin.version}</version>
                    <configuration>
                        <jvmTarget>${kotlin.compiler.jvmTarget}</jvmTarget>
                    </configuration>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-jar-plugin</artifactId>
                    <version>3.4.2</version>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-dependency-plugin</artifactId>
                    <version>3.8.1</version>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-antrun-plugin</artifactId>
                    <version>3.1.0</version>
                </plugin>
            </plugins>
        </pluginManagement>
    </build>
</project>
```

- [ ] **Step 4: 修改 boot pom**

在 `fxgl3d-boot/pom.xml` 做以下修改：

1. `<modelVersion>` 后加 parent：

```xml
    <parent>
        <groupId>com.bingbaihanji</groupId>
        <artifactId>fxgl3d-parent</artifactId>
        <version>1.0-SNAPSHOT</version>
    </parent>
```

2. 将 `<artifactId>fxgl3d</artifactId>` 改为：

```xml
    <artifactId>fxgl3d-boot</artifactId>
```

3. 在 `<build>` 开头加 `<finalName>`，保持产物名不变：

```xml
    <build>
        <finalName>fxgl3d-${project.version}</finalName>
        ...
```

4. 修改 antrun 的 `copy-to-bin` 输出路径，避免写到 `fxgl3d-boot/bin`：

```xml
<mkdir dir="${maven.multiModuleProjectDirectory}/bin/libs"/>
<copy todir="${maven.multiModuleProjectDirectory}/bin">
    <fileset dir="${project.build.directory}">
        <include name="${project.build.finalName}.jar"/>
    </fileset>
</copy>
<copy todir="${maven.multiModuleProjectDirectory}/bin/libs">
    <fileset dir="${project.build.directory}/libs"/>
</copy>
```

其余依赖、compiler/kotlin/jar/dependency 插件配置保持原样。

- [ ] **Step 5: 构建与打包**

```bash
mvn -q -DskipTests package
```

Expected: BUILD SUCCESS，`bin/fxgl3d-1.0-SNAPSHOT.jar` 与 `bin/libs/` 更新。

- [ ] **Step 6: 提交**

```bash
git add pom.xml fxgl3d-boot .gitignore
git commit -m "拆分多模块骨架，现有代码迁入 boot 模块"
```

---

## Task 2: 迁出 foundation

**Files:**
- Create: `fxgl3d-foundation/pom.xml`
- Create: `fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/model/`（迁入 8 个文件）
- Create: `fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/util/`（迁入 EventBus/Disposable/MathUtils/ArcballMath/TangentGenerator）
- Move: `fxgl3d-boot/src/test/kotlin/.../model/*.kt` → foundation test
- Move: `fxgl3d-boot/src/test/kotlin/.../method/common/TangentGeneratorTest.kt` → foundation test
- Modify: `fxgl3d-boot/pom.xml`（加 foundation 依赖、移除无用的 foundation 源码）
- Modify: `fxgl3d-boot/src/main/kotlin/.../loader/ObjLoader.kt`（TangentGenerator import）
- Modify: 根 `pom.xml` `<modules>`
- Create: `fxgl3d-boot/src/main/kotlin/.../bridge/EventBusUiAdapter.kt`
- Modify: `fxgl3d-boot/src/main/kotlin/.../view/ui/**`（`EventBus.subscribeUI` → `EventBusUiAdapter.subscribeUI`）

- [ ] **Step 1: 创建 foundation 模块 pom**

`fxgl3d-foundation/pom.xml`：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>com.bingbaihanji</groupId>
        <artifactId>fxgl3d-parent</artifactId>
        <version>1.0-SNAPSHOT</version>
    </parent>

    <artifactId>fxgl3d-foundation</artifactId>

    <dependencies>
        <dependency>
            <groupId>org.jetbrains.kotlin</groupId>
            <artifactId>kotlin-stdlib</artifactId>
            <version>${kotlin.version}</version>
        </dependency>
        <dependency>
            <groupId>org.joml</groupId>
            <artifactId>joml</artifactId>
            <version>1.10.5</version>
        </dependency>
        <dependency>
            <groupId>org.jetbrains.kotlin</groupId>
            <artifactId>kotlin-test</artifactId>
            <version>${kotlin.version}</version>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.junit.jupiter</groupId>
            <artifactId>junit-jupiter-api</artifactId>
            <version>${junit.version}</version>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.junit.jupiter</groupId>
            <artifactId>junit-jupiter-engine</artifactId>
            <version>${junit.version}</version>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-compiler-plugin</artifactId>
                <configuration>
                    <release>${maven.compiler.release}</release>
                </configuration>
            </plugin>
            <plugin>
                <groupId>org.jetbrains.kotlin</groupId>
                <artifactId>kotlin-maven-plugin</artifactId>
                <extensions>true</extensions>
                <configuration>
                    <jvmTarget>${kotlin.compiler.jvmTarget}</jvmTarget>
                    <sourceDirs>
                        <sourceDir>${project.basedir}/src/main/kotlin</sourceDir>
                        <sourceDir>${project.basedir}/src/main/java</sourceDir>
                    </sourceDirs>
                </configuration>
                <executions>
                    <execution>
                        <id>compile</id>
                        <phase>compile</phase>
                        <goals><goal>compile</goal></goals>
                    </execution>
                    <execution>
                        <id>test-compile</id>
                        <phase>test-compile</phase>
                        <goals><goal>test-compile</goal></goals>
                        <configuration>
                            <sourceDirs>
                                <sourceDir>${project.basedir}/src/test/kotlin</sourceDir>
                                <sourceDir>${project.basedir}/src/test/java</sourceDir>
                            </sourceDirs>
                        </configuration>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 2: 迁入源码**

```bash
mkdir -p fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/model fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/model
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/util/EventBus.kt fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/util/EventBus.kt
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/util/Disposable.kt fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/util/Disposable.kt
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/util/MathUtils.kt fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/util/MathUtils.kt
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/util/ArcballMath.kt fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/util/ArcballMath.kt
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/method/common/TangentGenerator.kt fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/util/TangentGenerator.kt
```

- [ ] **Step 3: 修改 TangentGenerator 包名与 ObjLoader import**

`TangentGenerator.kt` 第 1 行改为：

```kotlin
package com.bingbaihanji.fxgl3d.util
```

`ObjLoader.kt` 的 import 改为：

```kotlin
import com.bingbaihanji.fxgl3d.util.TangentGenerator
```

- [ ] **Step 4: 迁入测试**

```bash
mkdir -p fxgl3d-foundation/src/test/kotlin/com/bingbaihanji/fxgl3d/model
git mv fxgl3d-boot/src/test/kotlin/com/bingbaihanji/fxgl3d/model/ModelTest.kt fxgl3d-foundation/src/test/kotlin/com/bingbaihanji/fxgl3d/model/ModelTest.kt
git mv fxgl3d-boot/src/test/kotlin/com/bingbaihanji/fxgl3d/model/VertexTest.kt fxgl3d-foundation/src/test/kotlin/com/bingbaihanji/fxgl3d/model/VertexTest.kt
mkdir -p fxgl3d-foundation/src/test/kotlin/com/bingbaihanji/fxgl3d/util
git mv fxgl3d-boot/src/test/kotlin/com/bingbaihanji/fxgl3d/method/common/TangentGeneratorTest.kt fxgl3d-foundation/src/test/kotlin/com/bingbaihanji/fxgl3d/util/TangentGeneratorTest.kt
```

`TangentGeneratorTest.kt`：包名改为 `com.bingbaihanji.fxgl3d.util`，删除 `import com.bingbaihanji.fxgl3d.method.common.TangentGenerator`（同包无需 import）。

- [ ] **Step 5: 注册模块并给 boot 加依赖**

根 `pom.xml` `<modules>` 增加：

```xml
<module>fxgl3d-foundation</module>
```

`fxgl3d-boot/pom.xml` `<dependencies>` 增加：

```xml
<dependency>
    <groupId>com.bingbaihanji</groupId>
    <artifactId>fxgl3d-foundation</artifactId>
    <version>${project.version}</version>
</dependency>
```

- [ ] **Step 6: 拆掉 EventBus 的 JavaFX 依赖**

`EventBus.subscribeUI` 使用 `javafx.application.Platform`，foundation 不能依赖 JavaFX：

1. 迁入 foundation 的 `EventBus.kt` 删除 `subscribeUI` 和 `javafx.application.Platform` import，只保留纯 `publish/subscribe`。
2. boot 新建 `bridge/EventBusUiAdapter.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.bridge

import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.application.Platform
import kotlin.reflect.KClass

object EventBusUiAdapter {
    inline fun <reified T : Any> subscribeUI(noinline handler: (T) -> Unit): EventBus.Subscription =
        EventBus.subscribe<T> { event -> Platform.runLater { handler(event) } }
}
```

3. 将 `view/ui/**` 中所有 `EventBus.subscribeUI` 改为 `EventBusUiAdapter.subscribeUI` 并补充 import。

- [ ] **Step 7: 编译与测试**

```bash
mvn -q -DskipTests compile
mvn -q -pl fxgl3d-foundation test
```

Expected: 两个命令均 BUILD SUCCESS。

- [ ] **Step 8: 提交**

```bash
git add pom.xml fxgl3d-foundation fxgl3d-boot
git commit -m "迁出 foundation 模块，沉淀模型数据与通用工具"
```

---

## Task 3: 迁出 algorithm

**Files:**
- Create: `fxgl3d-algorithm/pom.xml`
- Move: `fxgl3d-boot/src/main/kotlin/.../method/` → `fxgl3d-algorithm/src/main/kotlin/.../method/`
- Move: `fxgl3d-boot/src/test/kotlin/.../method/`（除已迁走的 TangentGeneratorTest）→ algorithm test
- Modify: `fxgl3d-boot/pom.xml`
- Modify: 根 `pom.xml` `<modules>`

- [ ] **Step 1: 创建 algorithm 模块 pom**

复制 Task 2 的 foundation pom，替换：

- `<artifactId>fxgl3d-foundation</artifactId>` → `<artifactId>fxgl3d-algorithm</artifactId>`
- 依赖改为：

```xml
<dependency>
    <groupId>com.bingbaihanji</groupId>
    <artifactId>fxgl3d-foundation</artifactId>
    <version>${project.version}</version>
</dependency>
<dependency>
    <groupId>org.jetbrains.kotlin</groupId>
    <artifactId>kotlin-stdlib</artifactId>
    <version>${kotlin.version}</version>
</dependency>
<dependency>
    <groupId>org.joml</groupId>
    <artifactId>joml</artifactId>
    <version>1.10.5</version>
</dependency>
<dependency>
    <groupId>org.slf4j</groupId>
    <artifactId>slf4j-api</artifactId>
    <version>2.0.17</version>
</dependency>
<dependency>
    <groupId>org.junit.jupiter</groupId>
    <artifactId>junit-jupiter-api</artifactId>
    <version>${junit.version}</version>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>org.junit.jupiter</groupId>
    <artifactId>junit-jupiter-engine</artifactId>
    <version>${junit.version}</version>
    <scope>test</scope>
</dependency>
```

- [ ] **Step 2: 迁入源码与测试**

```bash
mkdir -p fxgl3d-algorithm/src/main/kotlin/com/bingbaihanji/fxgl3d
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/method fxgl3d-algorithm/src/main/kotlin/com/bingbaihanji/fxgl3d/method
mkdir -p fxgl3d-algorithm/src/test/kotlin/com/bingbaihanji/fxgl3d
git mv fxgl3d-boot/src/test/kotlin/com/bingbaihanji/fxgl3d/method fxgl3d-algorithm/src/test/kotlin/com/bingbaihanji/fxgl3d/method
```

- [ ] **Step 3: 注册模块并给 boot 加依赖**

根 `pom.xml` `<modules>` 增加 `<module>fxgl3d-algorithm</module>`。

`fxgl3d-boot/pom.xml` 增加：

```xml
<dependency>
    <groupId>com.bingbaihanji</groupId>
    <artifactId>fxgl3d-algorithm</artifactId>
    <version>${project.version}</version>
</dependency>
```

- [ ] **Step 4: 编译与测试**

```bash
mvn -q -DskipTests compile
mvn -q -pl fxgl3d-algorithm test
```

Expected: BUILD SUCCESS。

- [ ] **Step 5: 提交**

```bash
git add pom.xml fxgl3d-algorithm fxgl3d-boot
git commit -m "迁出 algorithm 模块，算法层可独立复用"
```

---

## Task 4: 创建 api 模块与基础契约（纯 Java）

**Files:**
- Create: `fxgl3d-api/pom.xml`
- Create: `fxgl3d-api/src/main/java/com/bingbaihanji/fxgl3d/api/draw/package-info.java`
- Create: `fxgl3d-api/src/main/java/com/bingbaihanji/fxgl3d/api/loader/package-info.java`
- Create: `fxgl3d-api/src/main/java/com/bingbaihanji/fxgl3d/api/platform/package-info.java`
- Create: draw 基础类型与 `Renderer` 接口
- Create: loader SPI 与 `LoaderRegistry`
- Create: `UiDispatcher`
- Modify: 根 `pom.xml`、`fxgl3d-boot/pom.xml`

- [ ] **Step 1: 创建纯 Java 模块 pom**

`fxgl3d-api/pom.xml`：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>com.bingbaihanji</groupId>
        <artifactId>fxgl3d-parent</artifactId>
        <version>1.0-SNAPSHOT</version>
    </parent>

    <artifactId>fxgl3d-api</artifactId>

    <dependencies>
        <dependency>
            <groupId>com.bingbaihanji</groupId>
            <artifactId>fxgl3d-foundation</artifactId>
            <version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>org.joml</groupId>
            <artifactId>joml</artifactId>
            <version>1.10.5</version>
        </dependency>
        <dependency>
            <groupId>org.jspecify</groupId>
            <artifactId>jspecify</artifactId>
            <version>1.0.0</version>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-compiler-plugin</artifactId>
                <configuration>
                    <release>${maven.compiler.release}</release>
                </configuration>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 2: 注册模块并给 boot 加依赖**

根 `pom.xml` `<modules>` 增加 `<module>fxgl3d-api</module>`。

`fxgl3d-boot/pom.xml` 增加：

```xml
<dependency>
    <groupId>com.bingbaihanji</groupId>
    <artifactId>fxgl3d-api</artifactId>
    <version>${project.version}</version>
</dependency>
```

- [ ] **Step 3: 包级空安全声明**

三个 `package-info.java` 分别写入：

```java
@NullMarked
package com.bingbaihanji.fxgl3d.api.draw;

import org.jspecify.annotations.NullMarked;
```

```java
@NullMarked
package com.bingbaihanji.fxgl3d.api.loader;

import org.jspecify.annotations.NullMarked;
```

```java
@NullMarked
package com.bingbaihanji.fxgl3d.api.platform;

import org.jspecify.annotations.NullMarked;
```

- [ ] **Step 4: draw 基础类型**

`api/draw/MeshHandle.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

/** 不透明 GPU 网格句柄。core 只持有它，不接触 VAO/VBO。 */
public interface MeshHandle {
}
```

`api/draw/VertexFormat.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

/** 顶点格式。当前只有标准 16 float 布局。 */
public enum VertexFormat {
    STANDARD_16F(16);

    private final int floatCount;

    VertexFormat(int floatCount) {
        this.floatCount = floatCount;
    }

    public int getFloatCount() {
        return floatCount;
    }
}
```

`api/draw/PrimitiveTopology.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

public enum PrimitiveTopology {
    TRIANGLES,
    LINES,
    POINTS
}
```

`api/draw/Bounds3.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

import org.joml.Vector3f;

/** 轴对齐包围盒，替代 foundation 中的 kotlin.Pair AABB。 */
public record Bounds3(
        float minX, float minY, float minZ,
        float maxX, float maxY, float maxZ) {

    public static Bounds3 empty() {
        return new Bounds3(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
    }

    public static Bounds3 of(Vector3f min, Vector3f max) {
        return new Bounds3(min.x, min.y, min.z, max.x, max.y, max.z);
    }

    public boolean isEmpty() {
        return minX > maxX || minY > maxY || minZ > maxZ;
    }
}
```

`api/draw/Rgba.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

public record Rgba(float r, float g, float b, float a) {
    public static final Rgba WHITE = new Rgba(1f, 1f, 1f, 1f);
    public static final Rgba BLACK = new Rgba(0f, 0f, 0f, 1f);
}
```

`api/draw/LightType.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

public enum LightType {
    DIRECTIONAL,
    POINT
}
```

`api/draw/EnvironmentStatus.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

public enum EnvironmentStatus {
    NONE,
    LOADING,
    READY,
    FAILED
}
```

`api/draw/GpuTaskQueue.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

/** 非 GL 线程向渲染线程提交任务的队列。 */
public interface GpuTaskQueue {
    void enqueue(Runnable task);
}
```

`api/draw/ImageData.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

import java.nio.ByteBuffer;

/** 截图原始像素（RGBA8），由 gui 负责编码保存。 */
public record ImageData(int width, int height, ByteBuffer rgba) {
}
```

`api/draw/RenderStats.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

/** 渲染统计快照。字段可按现有 GPUProfiler 输出增补，但必须是纯数据。 */
public record RenderStats(
        float frameTimeMs,
        float gpuTimeMs,
        int drawCalls,
        long triangleCount,
        long pointCount) {

    public static RenderStats empty() {
        return new RenderStats(0f, 0f, 0, 0L, 0L);
    }
}
```

- [ ] **Step 5: Renderer 与网格数据契约**

`api/draw/RenderMeshData.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

import org.jspecify.annotations.Nullable;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/** 一次网格上传所需的 CPU 数据，仅几何，不包含材质。
 *  vertices 为 null 时表示 LOD 共享 base 的顶点 VBO（点云 LOD）。 */
public final class RenderMeshData {
    private final @Nullable FloatBuffer vertices;
    private final IntBuffer indices;
    private final int vertexCount;
    private final int indexCount;
    private final VertexFormat format;
    private final PrimitiveTopology topology;

    public RenderMeshData(@Nullable FloatBuffer vertices, IntBuffer indices,
                          int vertexCount, int indexCount,
                          VertexFormat format, PrimitiveTopology topology) {
        this.vertices = vertices;
        this.indices = indices;
        this.vertexCount = vertexCount;
        this.indexCount = indexCount;
        this.format = format;
        this.topology = topology;
    }

    public @Nullable FloatBuffer getVertices() { return vertices; }
    public IntBuffer getIndices() { return indices; }
    public int getVertexCount() { return vertexCount; }
    public int getIndexCount() { return indexCount; }
    public VertexFormat getFormat() { return format; }
    public PrimitiveTopology getTopology() { return topology; }
}
```

`api/draw/Renderer.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

/** 渲染后端契约。core 只依赖本接口，不出现 LWJGL/GL 类型。 */
public interface Renderer {
    void init();

    void resize(int width, int height);

    void render(RenderFrame frame);

    void dispose();

    MeshHandle createMesh(RenderMeshData data);

    MeshHandle createLodMesh(RenderMeshData data, MeshHandle base);

    void destroyMesh(MeshHandle handle);

    /** CPU 蒙皮后更新顶点缓冲；GL 线程调用。 */
    void updateSkinnedMesh(MeshHandle handle, java.nio.FloatBuffer vertexData);

    void loadEnvironmentMap(String path);

    EnvironmentStatus getEnvironmentStatus();

    void reloadShaders();

    void requestPick(int x, int y);

    /** 返回 pickId；-1 表示无结果。 */
    int pollPickId();

    ImageData readPixels();

    RenderStats getStats();

    GpuTaskQueue getGpuTasks();
}
```

- [ ] **Step 6: loader 契约**

`api/loader/ModelInfo.java`：

```java
package com.bingbaihanji.fxgl3d.api.loader;

import com.bingbaihanji.fxgl3d.api.draw.Bounds3;

public record ModelInfo(
        int vertexCount,
        int triangleCount,
        boolean hasNormals,
        boolean hasTexCoords,
        boolean hasColors,
        Bounds3 bounds) {
}
```

`api/loader/ModelLoadException.java`：

```java
package com.bingbaihanji.fxgl3d.api.loader;

public class ModelLoadException extends RuntimeException {
    public ModelLoadException(String message) { super(message); }
    public ModelLoadException(String message, Throwable cause) { super(message, cause); }
}
```

`api/loader/UnsupportedFormatException.java`：

```java
package com.bingbaihanji.fxgl3d.api.loader;

public class UnsupportedFormatException extends RuntimeException {
    public UnsupportedFormatException(String extension) {
        super("Unsupported format: " + extension);
    }
}
```

`api/loader/LoadedModel.java`：

```java
package com.bingbaihanji.fxgl3d.api.loader;

import com.bingbaihanji.fxgl3d.model.AnimationClip;
import com.bingbaihanji.fxgl3d.model.Model;
import com.bingbaihanji.fxgl3d.model.SkinningData;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/** 加载结果：模型 + 动画/蒙皮/骨骼映射，替代 GltfLoader 的 lastAnimations 等 side-channel。 */
public record LoadedModel(
        Model model,
        List<AnimationClip> animations,
        @Nullable SkinningData skinningData,
        Map<String, String> boneToNode) {

    public static LoadedModel of(Model model) {
        return new LoadedModel(model, List.of(), null, Map.of());
    }
}
```

`api/loader/ModelLoader.java`：

```java
package com.bingbaihanji.fxgl3d.api.loader;

import java.util.List;

public interface ModelLoader {
    List<String> getExtensions();

    LoadedModel load(String path);

    ModelInfo probe(String path);
}
```

`api/loader/ModelWriter.java`：

```java
package com.bingbaihanji.fxgl3d.api.loader;

import com.bingbaihanji.fxgl3d.model.Model;
import com.bingbaihanji.fxgl3d.model.Transform;

public interface ModelWriter {
    String getExtension();

    default void write(Model model, String path) {
        write(model, new Transform(), path);
    }

    void write(Model model, Transform transform, String path);
}
```

`api/loader/LoaderRegistry.java`：

```java
package com.bingbaihanji.fxgl3d.api.loader;

import com.bingbaihanji.fxgl3d.model.Model;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 扩展名到加载器的通用注册表，不包含任何具体 loader。 */
public class LoaderRegistry {
    private final Map<String, ModelLoader> loaders = new HashMap<>();

    public void register(ModelLoader loader) {
        for (String ext : loader.getExtensions()) {
            loaders.put(normalize(ext), loader);
        }
    }

    public LoadedModel load(String path) {
        return loaderFor(path).load(path);
    }

    public ModelInfo probe(String path) {
        return loaderFor(path).probe(path);
    }

    public List<String> getSupportedExtensions() {
        return new ArrayList<>(loaders.keySet());
    }

    public ModelLoader getLoader(String ext) {
        return loaders.get(normalize(ext));
    }

    private ModelLoader loaderFor(String path) {
        String name = new File(path).getName();
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 ? name.substring(dot + 1) : "";
        ModelLoader loader = loaders.get(normalize(ext));
        if (loader == null) {
            throw new UnsupportedFormatException(ext.toLowerCase());
        }
        return loader;
    }

    private String normalize(String ext) {
        String lower = ext.toLowerCase();
        return lower.startsWith(".") ? lower : "." + lower;
    }
}
```

- [ ] **Step 7: 平台端口与导出注册表**

同时创建 `api/loader/ModelWriterRegistry.java`（代码见 Task 9 的完整片段），供 core 导出模型使用。

`api/platform/UiDispatcher.java`：

```java
package com.bingbaihanji.fxgl3d.api.platform;

/** 把任务派发回 UI 线程。gui 用 JavaFX Platform.runLater 实现。 */
public interface UiDispatcher {
    void post(Runnable task);

    boolean isUiThread();
}
```

- [ ] **Step 8: 编译 api 模块**

```bash
mvn -q -pl fxgl3d-api -am -DskipTests compile
```

Expected: BUILD SUCCESS。若 Java 编译报找不到 `kotlin.Pair` 等，检查是否在 api 中泄漏了 foundation 的 typealias；`Bounds3` 必须替代 `AABB`。

- [ ] **Step 9: 提交**

```bash
git add pom.xml fxgl3d-api fxgl3d-boot/pom.xml
git commit -m "新增 api 模块，沉淀纯 Java 契约与加载器 SPI"
```

---

## Task 5: api 渲染 DTO（RenderFrame / RenderItem / Overlay / Settings）

**Files:** 全部在 `fxgl3d-api/src/main/java/com/bingbaihanji/fxgl3d/api/draw/` 下新建；同时修改 `Renderer.java`，补上 `void render(RenderFrame frame);` 并删除 TODO 注释。

- [ ] **Step 1: 创建 `MaterialData.java`**

```java
package com.bingbaihanji.fxgl3d.api.draw;

import org.jspecify.annotations.Nullable;

/** 单个子网格的材质快照；renderer 按路径自行加载/缓存纹理。 */
public final class MaterialData {
    private String materialName = "";
    private @Nullable String diffuseTexturePath;
    private @Nullable String normalTexturePath;
    private @Nullable String metallicRoughnessTexturePath;
    private @Nullable String aoTexturePath;
    private @Nullable String emissiveTexturePath;
    private @Nullable String specularTexturePath;
    private @Nullable String opacityTexturePath;
    private @Nullable String roughnessTexturePath;
    private @Nullable String metallicTexturePath;

    private float opacity = 1f;
    private float shininess = 32f;
    private float normalBumpMultiplier = 1f;
    private boolean hasSpecularSourceMaterial;

    private Rgba specularColor = Rgba.WHITE;
    private Rgba emissiveFactor = Rgba.BLACK;
    private float metallic;
    private float roughness = 0.5f;
    private float ao = 1f;

    // 为 materialName、9 个路径、6 个标量/颜色字段分别生成 getter/setter。
    // 路径 getter 返回 @Nullable String；其余返回对应类型。
}
```

- [ ] **Step 2: 创建 `RenderSubMesh.java`**

```java
package com.bingbaihanji.fxgl3d.api.draw;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** SceneObject 内单个 MeshEntry 的渲染快照，core 复用。 */
public final class RenderSubMesh {
    private @Nullable MeshHandle baseMesh;
    private List<MeshHandle> lodMeshes = List.of();
    private int selectedLodIndex;          // 0=base，1..n=lodMeshes[i-1]
    private PrimitiveTopology topology = PrimitiveTopology.TRIANGLES;
    private int vertexCount;
    private int indexCount;
    private int meshIndex;
    private final MaterialData material = new MaterialData();

    public @Nullable MeshHandle getBaseMesh() { return baseMesh; }
    public void setBaseMesh(@Nullable MeshHandle baseMesh) { this.baseMesh = baseMesh; }

    public List<MeshHandle> getLodMeshes() { return lodMeshes; }
    public void setLodMeshes(List<MeshHandle> lodMeshes) { this.lodMeshes = lodMeshes; }

    public int getSelectedLodIndex() { return selectedLodIndex; }
    public void setSelectedLodIndex(int selectedLodIndex) { this.selectedLodIndex = selectedLodIndex; }

    public PrimitiveTopology getTopology() { return topology; }
    public void setTopology(PrimitiveTopology topology) { this.topology = topology; }

    public int getVertexCount() { return vertexCount; }
    public void setVertexCount(int vertexCount) { this.vertexCount = vertexCount; }
    public int getIndexCount() { return indexCount; }
    public void setIndexCount(int indexCount) { this.indexCount = indexCount; }
    public int getMeshIndex() { return meshIndex; }
    public void setMeshIndex(int meshIndex) { this.meshIndex = meshIndex; }
    public MaterialData getMaterial() { return material; }

    /** Geometry/PBR 用：按 selectedLodIndex 选句柄；base-only pass 直接用 getBaseMesh()。 */
    public @Nullable MeshHandle getActiveMesh() {
        if (selectedLodIndex > 0 && selectedLodIndex <= lodMeshes.size()) {
            return lodMeshes.get(selectedLodIndex - 1);
        }
        return baseMesh;
    }
}
```

- [ ] **Step 3: 创建 `RenderItem.java`**

```java
package com.bingbaihanji.fxgl3d.api.draw;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** 一个可见 SceneObject 的渲染快照；GL 线程独占、按对象复用。 */
public final class RenderItem {
    private String itemKey = "";
    private int pickId = -1;
    private boolean visible = true;
    private boolean transparent;
    private boolean materialOverride;

    private final Matrix4f modelMatrix = new Matrix4f();
    private final Vector3f worldPosition = new Vector3f();
    private float scaleX = 1f;

    private Bounds3 bounds = Bounds3.empty();
    private float boundingRadius = 1f;
    private final Vector3f modelCenter = new Vector3f();

    private final List<RenderSubMesh> subMeshes = new ArrayList<>();
    private int subMeshCount;

    public String getItemKey() { return itemKey; }
    public void setItemKey(String itemKey) { this.itemKey = itemKey; }
    public int getPickId() { return pickId; }
    public void setPickId(int pickId) { this.pickId = pickId; }
    public boolean isVisible() { return visible; }
    public void setVisible(boolean visible) { this.visible = visible; }
    public boolean isTransparent() { return transparent; }
    public void setTransparent(boolean transparent) { this.transparent = transparent; }
    public boolean isMaterialOverride() { return materialOverride; }
    public void setMaterialOverride(boolean materialOverride) { this.materialOverride = materialOverride; }

    public Matrix4f getModelMatrix() { return modelMatrix; }
    public Vector3f getWorldPosition() { return worldPosition; }
    public float getScaleX() { return scaleX; }
    public void setScaleX(float scaleX) { this.scaleX = scaleX; }

    public Bounds3 getBounds() { return bounds; }
    public void setBounds(Bounds3 bounds) { this.bounds = bounds; }
    public float getBoundingRadius() { return boundingRadius; }
    public void setBoundingRadius(float boundingRadius) { this.boundingRadius = boundingRadius; }
    public Vector3f getModelCenter() { return modelCenter; }

    /** core 按 meshIndex 获取/复用子网格槽位。 */
    public RenderSubMesh getOrCreateSubMesh(int index) {
        while (subMeshes.size() <= index) {
            subMeshes.add(new RenderSubMesh());
        }
        return subMeshes.get(index);
    }

    public void setSubMeshCount(int count) { this.subMeshCount = count; }
    public int getSubMeshCount() { return subMeshCount; }
    public RenderSubMesh getSubMesh(int index) { return subMeshes.get(index); }
}
```

- [ ] **Step 4: 光源与测量 DTO**

`DirectionalLightData.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

import org.joml.Vector3f;

public record DirectionalLightData(
        Vector3f direction, Rgba color, float intensity, boolean castsShadows) {
}
```

`PointLightData.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

import org.joml.Vector3f;

public record PointLightData(
        Vector3f position, Rgba color, float intensity, float attenuation) {
}
```

`MeasurementData.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

import org.joml.Vector3f;
import java.util.List;

public record MeasurementData(List<Vector3f> points, Rgba color) {
}
```

`SnapPointData.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

import org.joml.Vector3f;

public record SnapPointData(Vector3f position, long placedAtNanos) {
}
```

- [ ] **Step 5: 创建 `OverlayData.java`**

```java
package com.bingbaihanji.fxgl3d.api.draw;

import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** 叠加层数据；网格/轴/包围盒开关在 RenderSettings.debug 中。 */
public final class OverlayData {
    private float gridCenterX;
    private float gridCenterZ;
    private float gridSize = 10f;
    private float gridStep = 1f;
    private long gridVersion;

    private final List<MeasurementData> measurements = new ArrayList<>();
    private final List<Vector3f> pendingPoints = new ArrayList<>();
    private @Nullable Vector3f previewPoint;
    private final List<SnapPointData> snapPoints = new ArrayList<>();

    private boolean showTrackball;
    private final Vector3f trackballCenter = new Vector3f();
    private float trackballRadius = 1f;

    public float getGridCenterX() { return gridCenterX; }
    public void setGridCenterX(float gridCenterX) { this.gridCenterX = gridCenterX; }
    public float getGridCenterZ() { return gridCenterZ; }
    public void setGridCenterZ(float gridCenterZ) { this.gridCenterZ = gridCenterZ; }
    public float getGridSize() { return gridSize; }
    public void setGridSize(float gridSize) { this.gridSize = gridSize; }
    public float getGridStep() { return gridStep; }
    public void setGridStep(float gridStep) { this.gridStep = gridStep; }
    public long getGridVersion() { return gridVersion; }
    public void setGridVersion(long gridVersion) { this.gridVersion = gridVersion; }

    public List<MeasurementData> getMeasurements() { return measurements; }
    public List<Vector3f> getPendingPoints() { return pendingPoints; }
    public @Nullable Vector3f getPreviewPoint() { return previewPoint; }
    public void setPreviewPoint(@Nullable Vector3f previewPoint) { this.previewPoint = previewPoint; }
    public List<SnapPointData> getSnapPoints() { return snapPoints; }

    public boolean isShowTrackball() { return showTrackball; }
    public void setShowTrackball(boolean showTrackball) { this.showTrackball = showTrackball; }
    public Vector3f getTrackballCenter() { return trackballCenter; }
    public float getTrackballRadius() { return trackballRadius; }
    public void setTrackballRadius(float trackballRadius) { this.trackballRadius = trackballRadius; }

    public void reset() {
        measurements.clear();
        pendingPoints.clear();
        previewPoint = null;
        snapPoints.clear();
    }
}
```

- [ ] **Step 6: 创建设置快照**

每个 group 用 Java record + 静态 `defaults()` + 内部 `Builder`。以 `DebugSettings` 为例：

```java
package com.bingbaihanji.fxgl3d.api.draw;

public record DebugSettings(
        boolean showWireframe,
        boolean showNormals,
        boolean showBoundingBox,
        boolean showGrid,
        boolean showCoordinateAxes,
        boolean showMeasurements,
        boolean showTrackball,
        float pointSize,
        float normalLength) {

    public static DebugSettings defaults() {
        return new DebugSettings(false, false, false, true, false, true, true, 0.8f, 0.1f);
    }

    public Builder toBuilder() {
        return new Builder()
                .showWireframe(showWireframe).showNormals(showNormals)
                .showBoundingBox(showBoundingBox).showGrid(showGrid)
                .showCoordinateAxes(showCoordinateAxes).showMeasurements(showMeasurements)
                .showTrackball(showTrackball).pointSize(pointSize).normalLength(normalLength);
    }

    public static final class Builder {
        private boolean showWireframe;
        private boolean showNormals;
        private boolean showBoundingBox;
        private boolean showGrid = true;
        private boolean showCoordinateAxes;
        private boolean showMeasurements = true;
        private boolean showTrackball = true;
        private float pointSize = 0.8f;
        private float normalLength = 0.1f;

        public Builder showWireframe(boolean v) { this.showWireframe = v; return this; }
        public Builder showNormals(boolean v) { this.showNormals = v; return this; }
        public Builder showBoundingBox(boolean v) { this.showBoundingBox = v; return this; }
        public Builder showGrid(boolean v) { this.showGrid = v; return this; }
        public Builder showCoordinateAxes(boolean v) { this.showCoordinateAxes = v; return this; }
        public Builder showMeasurements(boolean v) { this.showMeasurements = v; return this; }
        public Builder showTrackball(boolean v) { this.showTrackball = v; return this; }
        public Builder pointSize(float v) { this.pointSize = v; return this; }
        public Builder normalLength(float v) { this.normalLength = v; return this; }
        public DebugSettings build() {
            return new DebugSettings(showWireframe, showNormals, showBoundingBox, showGrid,
                    showCoordinateAxes, showMeasurements, showTrackball, pointSize, normalLength);
        }
    }
}
```

其余 group 按同样模式创建（每个 record 都提供 `defaults()`、`toBuilder()` 和内部 `Builder`）：

- `PipelineSettings.java` 字段：`usePBR, postProcessing, msaaSamples, showTexture, cullFace, occlusionCulling, lodEnabled, lodDistances(float[]), clipPlaneEnabled, clipNormalX, clipNormalY, clipNormalZ, clipOffset`。默认值取 `Config.kt` 当前默认（`usePBR=true`、`postProcessing=true`、`msaaSamples=4`、`showTexture=true`、`cullFace=true`、`occlusionCulling=true`、`lodEnabled=false`、`lodDistances={15,30,60}`、`clipPlaneEnabled=false`、`clipNormalY=-1`）。
- `ColorSettings.java` 字段：`backgroundColor, baseColor, fogColor`（`Rgba`）。默认 `backgroundColor=(0.2,0.2,0.25,1)`、`baseColor=WHITE`、`fogColor` 取 `Config.kt` 当前默认。
- `LightingSettings.java` 字段：`ambientStrength(0.65f), emissiveIntensity(0.25f)`。
- `FogSettings.java` 字段：`fogMode(0), fogDensity(0.05f), fogHeightFalloff(0.01f)`。
- `PostProcessSettings.java` 字段：`ssaoEnabled, ssaoSamples(16), ssaoRadius(1.5f), ssaoIntensity(1f), ssrEnabled, ssrMaxDistance(50f), ssrStepSize(0.5f), ssrThickness(0.5f), ssrMaxSteps(64), ssrFadeEdge(0.1f), bloomEnabled, bloomThreshold(1f), bloomIntensity(0.5f), fxaaEnabled, tonemapEnabled`。
- `EnvironmentSettings.java` 字段：`showSkybox, skyboxMode(0)`。

`RenderSettings.java`：

```java
package com.bingbaihanji.fxgl3d.api.draw;

public record RenderSettings(
        DebugSettings debug,
        PipelineSettings pipeline,
        ColorSettings colors,
        LightingSettings lighting,
        FogSettings fog,
        PostProcessSettings postProcess,
        EnvironmentSettings environment) {

    public static RenderSettings defaults() {
        return new RenderSettings(
                DebugSettings.defaults(),
                PipelineSettings.defaults(),
                ColorSettings.defaults(),
                LightingSettings.defaults(),
                FogSettings.defaults(),
                PostProcessSettings.defaults(),
                EnvironmentSettings.defaults());
    }

    public RenderSettings withDebug(DebugSettings debug) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withPipeline(PipelineSettings pipeline) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withColors(ColorSettings colors) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withLighting(LightingSettings lighting) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withFog(FogSettings fog) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withPostProcess(PostProcessSettings postProcess) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withEnvironment(EnvironmentSettings environment) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
}
```

- [ ] **Step 7: 创建 `RenderFrame.java`**

```java
package com.bingbaihanji.fxgl3d.api.draw;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** 每帧渲染快照；GL 线程构建并同步消费，列表与 item 由 core 复用。 */
public final class RenderFrame {
    private final Matrix4f viewMatrix = new Matrix4f();
    private final Matrix4f projectionMatrix = new Matrix4f();
    private int viewportWidth;
    private int viewportHeight;

    private final Vector3f cameraPosition = new Vector3f();
    private final Vector3f cameraTarget = new Vector3f();
    private final Vector3f cameraForward = new Vector3f(0f, 0f, -1f);
    private final Vector3f cameraUp = new Vector3f(0f, 1f, 0f);
    private final Vector3f cameraRight = new Vector3f(1f, 0f, 0f);
    private float cameraNear = 0.1f;
    private float cameraFar = 1000f;
    private float cameraFov = 60f;
    private float targetDistance = 5f;
    private boolean orthographic;

    private Rgba ambientColor = Rgba.WHITE;
    private final List<DirectionalLightData> directionalLights = new ArrayList<>();
    private final List<PointLightData> pointLights = new ArrayList<>();

    private final List<RenderItem> items = new ArrayList<>();
    private int selectedPickId = -1;
    private boolean suppressOutline;
    private final OverlayData overlay = new OverlayData();
    private RenderSettings settings = RenderSettings.defaults();
    private long frameTimeNanos;

    public Matrix4f getViewMatrix() { return viewMatrix; }
    public Matrix4f getProjectionMatrix() { return projectionMatrix; }
    public int getViewportWidth() { return viewportWidth; }
    public void setViewportWidth(int w) { this.viewportWidth = w; }
    public int getViewportHeight() { return viewportHeight; }
    public void setViewportHeight(int h) { this.viewportHeight = h; }

    public Vector3f getCameraPosition() { return cameraPosition; }
    public Vector3f getCameraTarget() { return cameraTarget; }
    public Vector3f getCameraForward() { return cameraForward; }
    public Vector3f getCameraUp() { return cameraUp; }
    public Vector3f getCameraRight() { return cameraRight; }
    public float getCameraNear() { return cameraNear; }
    public void setCameraNear(float v) { this.cameraNear = v; }
    public float getCameraFar() { return cameraFar; }
    public void setCameraFar(float v) { this.cameraFar = v; }
    public float getCameraFov() { return cameraFov; }
    public void setCameraFov(float v) { this.cameraFov = v; }
    public float getTargetDistance() { return targetDistance; }
    public void setTargetDistance(float v) { this.targetDistance = v; }
    public boolean isOrthographic() { return orthographic; }
    public void setOrthographic(boolean v) { this.orthographic = v; }

    public Rgba getAmbientColor() { return ambientColor; }
    public void setAmbientColor(Rgba c) { this.ambientColor = c; }
    public List<DirectionalLightData> getDirectionalLights() { return directionalLights; }
    public List<PointLightData> getPointLights() { return pointLights; }

    public List<RenderItem> getItems() { return items; }
    public int getSelectedPickId() { return selectedPickId; }
    public void setSelectedPickId(int id) { this.selectedPickId = id; }
    public boolean isSuppressOutline() { return suppressOutline; }
    public void setSuppressOutline(boolean v) { this.suppressOutline = v; }

    public OverlayData getOverlay() { return overlay; }
    public RenderSettings getSettings() { return settings; }
    public void setSettings(RenderSettings settings) { this.settings = settings; }
    public long getFrameTimeNanos() { return frameTimeNanos; }
    public void setFrameTimeNanos(long v) { this.frameTimeNanos = v; }

    /** 每帧开头由 core 调用；保留 item 对象但清空可见列表。 */
    public void resetFrame() {
        items.clear();
        directionalLights.clear();
        pointLights.clear();
        selectedPickId = -1;
        suppressOutline = false;
        overlay.reset();
    }
}
```

- [ ] **Step 8: 编译 api**

```bash
mvn -q -pl fxgl3d-api -am -DskipTests compile
```

Expected: BUILD SUCCESS。确认 `Renderer.java` 已有 `render(RenderFrame frame)` 且 TODO 消失。

- [ ] **Step 9: 提交**

```bash
git add fxgl3d-api
git commit -m "补齐渲染契约快照，core 与 draw 的边界数据结构定型"
```

---

## Task 6: SceneObject 去 GL 化 + core 侧状态（仍在 boot）

**Files:**
- Modify: `fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/controller/SceneObject.kt`
- Modify: `.../controller/SceneManager.kt`
- Modify: `.../controller/ModelImporter.kt`
- Modify: `.../controller/TaskRunner.kt`
- Modify: `.../controller/AlgorithmController.kt`
- Modify: `.../controller/SceneGraph.kt`
- Modify: `.../controller/AnimationPlayer.kt`
- Create: `.../controller/SettingsStore.kt`
- Create: `.../controller/LightingState.kt`
- Create: `.../bridge/RenderSettingsMapper.kt`
- Create: `.../bridge/JavaFxUiDispatcher.kt`
- Modify: `.../util/Config.kt`

### 6.1 SceneObject / MeshEntry

- [ ] **Step 1: 重写 `MeshEntry`**

```kotlin
class MeshEntry(
    val baseMesh: MeshHandle?,
    var lodMeshes: List<MeshHandle>?,
    val meshIndex: Int,
    val topology: PrimitiveTopology,
    val material: MaterialData,
) {
    val materialName: String? get() = material.materialName
    val texturePaths: List<String?> get() = listOf(
        material.diffuseTexturePath, material.normalTexturePath,
        material.metallicRoughnessTexturePath, material.aoTexturePath,
        material.emissiveTexturePath, material.specularTexturePath,
        material.opacityTexturePath, material.roughnessTexturePath,
        material.metallicTexturePath,
    )
}
```

`MaterialData` 已在 api 中包含 `materialName` 字段；供 `TextureViewer`/`MaterialPanel` 使用。

- [ ] **Step 2: `PendingMesh` 改类型并保留路径**

- `renderMode: Int` → `topology: PrimitiveTopology`；映射：

```kotlin
val topology = when (mesh.renderMode) {
    RenderMode.POINTS -> PrimitiveTopology.POINTS
    RenderMode.LINES -> PrimitiveTopology.LINES
    else -> PrimitiveTopology.TRIANGLES
}
```

- `vertData/idxData` 改用 `java.nio.FloatBuffer.allocate(...)` / `IntBuffer.allocate(...)`，删除 `org.lwjgl.BufferUtils`。
- `PendingMesh` 保留 9 个原始路径 + 材质标量 + `sourceMesh` + `meshIndex`；增加 `Material` 的 `specularColor/emissiveFactor/metallic/roughness/ao` 快照，供 upload 时填 `MaterialData`。

- [ ] **Step 3: 重写 `uploadToGPU` / `attachLodBuffers` / `skinAndUpdateGPU` / `dispose`**

```kotlin
fun upload(renderer: Renderer) {
    if (!needsGpuUpload) return
    meshEntries.forEach { disposeEntry(renderer) }
    meshEntries.clear()
    for (pm in pendingMeshes) {
        val buffer = renderer.createMesh(
            RenderMeshData(pm.vertData, pm.idxData, pm.vertexCount, pm.indexCount,
                VertexFormat.STANDARD_16F, pm.topology)
        )
        val mat = MaterialData().apply {
            materialName = pm.materialName
            diffuseTexturePath = pm.texturePath
            // ... 其余 8 个路径、opacity/shininess/...、颜色/标量
        }
        meshEntries.add(MeshEntry(buffer, null, pm.meshIndex, pm.topology, mat))
    }
    needsGpuUpload = false
    gpuReady = true
}

fun attachLodBuffers(renderer: Renderer, data: Map<Int, List<LodLevelData>>) {
    for (entry in meshEntries) {
        val levels = data[entry.meshIndex] ?: continue
        if (entry.lodMeshes != null || levels.isEmpty()) continue
        entry.lodMeshes = levels.map { lvl ->
            renderer.createLodMesh(
                RenderMeshData(lvl.vertData, lvl.idxData, lvl.vertexCount, lvl.indexCount,
                    VertexFormat.STANDARD_16F, entry.topology),
                entry.baseMesh
            )
        }
    }
}

fun skinAndUpdate(renderer: Renderer, boneMatrices: FloatArray, skinData: SkinningData) {
    // 保留现有 CPU 顶点计算，最后：
    renderer.updateSkinnedMesh(entry.baseMesh, vertexBuffer)
}

fun dispose(renderer: Renderer) {
    meshEntries.forEach { e ->
        e.baseMesh?.let(renderer::destroyMesh)
        e.lodMeshes?.forEach(renderer::destroyMesh)
    }
    meshEntries.clear()
}
```

- `MeshEntry.lodMeshes` 改为 `var lodMeshes: List<MeshHandle>?`。
- 删除 `boundingBoxVao/boundingBoxVbo`、`getActiveBuffer()`、`disposeEntry` 中的 `TextureCache.release`、`GL30.*`、`graphics.*` import。
- 删除 `vertexLayout()`（布局由 `VertexFormat.STANDARD_16F` 在 draw-opengl 内部定义）。
- `needsGpuUpload/gpuReady` 保留；所有上传方法只在 GL 线程调用。

### 6.2 SceneManager 注入化

- [ ] **Step 4: 改 `init` 签名与字段**

```kotlin
object SceneManager : Disposable {
    lateinit var loaderRegistry: LoaderRegistry
        private set
    lateinit var writerRegistry: ModelWriterRegistry
        private set
    lateinit var camera: ArcballCamera
        private set
    lateinit var renderer: Renderer
        private set
    lateinit var uiDispatcher: UiDispatcher
        private set
    lateinit var settings: SettingsStore
        private set
    val sceneGraph = SceneGraph
    val lighting = LightingState()
    val renderFrameBuilder = RenderFrameBuilder()
    ...
    fun init(
        loaderRegistry: LoaderRegistry,
        writerRegistry: ModelWriterRegistry,
        camera: ArcballCamera,
        renderer: Renderer,
        uiDispatcher: UiDispatcher,
        settings: SettingsStore,
    )
}
```

- 删除 `val renderer = Renderer(...)`、`gridHelper`、`gpuPicker`、`val animationPlayer = AnimationPlayer` 的 eager 构造（保留 animationPlayer 但作为注入/实例）。
- `initGL()` 只调用 `renderer.init()`；删除 `gpuPicker.init()`、`gridHelper.init()`、`setOverlayVAOs`。
- `processPendingUploads()` 改为遍历 `sceneGraph` 调用 `obj.upload(renderer)`；LOD attach 改为 `obj.attachLodBuffers(renderer, data)`。
- `scheduleLodGeneration` 的 `GlTaskQueue.submit` 改为 `renderer.getGpuTasks().enqueue { obj.attachLodBuffers(renderer, data) }`。
- `requestPick` → `renderer.requestPick(x,y)`；`processPendingPick` 在 GL 线程 `renderer.pollPickId()`，再按 `sceneGraph.allObjects` 的 pickId 映射回对象。删除 `GpuPicker`。
- `dispose()` → `renderer.dispose()` + `sceneGraph.dispose()`；删除 `TextureCache.clear()`、`gpuPicker.dispose()`、`gridHelper.dispose()`。
- `initGL`/`dispose` 由 ViewportPanel 调用保持。

- [ ] **Step 5: 模型加载使用 `LoadedModel`**

`ModelImporter` 改为：

```kotlin
class ModelImporter(...) {
    fun load(path: String): ImportResult {
        val loaded = loaderRegistry.load(path)
        // 返回 model / animations / skinningData / boneToNode / center / radius
    }
}
data class ImportResult(
    val model: Model,
    val animations: List<AnimationClip>,
    val skinningData: SkinningData?,
    val boneToNode: Map<String, String>,
    val modelCenter: Vector3f,
    val trackballRadius: Float,
)
```

`SceneManager.loadModel` 删除 `loader is GltfLoader` 强转与 `lastAnimations/lastSkinData/lastBoneToNode` 读取，改为使用 `ImportResult`；`modelCenter/trackballRadius` 存在 core 字段（供 `RenderFrameBuilder` 填 overlay），不再写 renderer。

- [ ] **Step 6: 新增 `SettingsStore` 与 `LightingState`**

`SettingsStore.kt`：

```kotlin
class SettingsStore {
    private val ref = AtomicReference(RenderSettings.defaults())
    fun current(): RenderSettings = ref.get()
    fun set(settings: RenderSettings) { ref.set(settings) }
    fun update(block: (RenderSettings) -> RenderSettings) {
        while (true) {
            val prev = ref.get()
            if (ref.compareAndSet(prev, block(prev))) return
        }
    }
}
```

`LightingState.kt`：

```kotlin
class LightingState {
    @Volatile var ambientColor: Rgba = Rgba.WHITE
    private val dirs = CopyOnWriteArrayList<DirectionalLightData>()
    private val points = CopyOnWriteArrayList<PointLightData>()
    fun directionalLights(): List<DirectionalLightData> = dirs.toList()
    fun pointLights(): List<PointLightData> = points.toList()
    fun setDirectionalLights(list: List<DirectionalLightData>) { dirs.clear(); dirs.addAll(list) }
    fun setPointLights(list: List<PointLightData>) { points.clear(); points.addAll(list) }
}
```

默认灯光从现有 `LightManager` 的默认值迁入（方向光/点光参数按 `LightManager.kt` 初始值）。

- [ ] **Step 7: `Config` 作为 UI → SettingsStore 的桥**

在 `bridge/` 下创建两个临时桥接文件（M8 随 gui 迁移；`EventBusUiAdapter` 已在 Task 2 创建）：

`bridge/JavaFxUiDispatcher.kt`：

```kotlin
class JavaFxUiDispatcher : UiDispatcher {
    override fun post(task: Runnable) { Platform.runLater(task) }
    override fun isUiThread(): Boolean = Platform.isFxApplicationThread()
}
```

`bridge/EventBusUiAdapter.kt` 已在 Task 2 创建，此处不重复。

`bridge/RenderSettingsMapper.kt`：把 `Config.render`（`RenderConfig`）逐字段映射到 api `RenderSettings`，并把 JavaFX `Color` 转 `Rgba`。

`Config.kt` 增加：

```kotlin
object Config {
    private lateinit var store: SettingsStore

    fun init(store: SettingsStore) {
        this.store = store
        store.set(RenderSettingsMapper.map(render))
    }

    // update 末尾
    fun update(block: (RenderConfig) -> RenderConfig) {
        // ...原逻辑...
        store.set(RenderSettingsMapper.map(render))
    }
}
```

`App`/`MainWindow` 在创建 `SettingsStore` 后调用 `Config.init(settings)`。

> 说明：M4–M7 期间 `Config` 与桥接文件暂留 boot；M8 一起迁 gui。core 不 import `Config`，只读 `SettingsStore`。

- [ ] **Step 8: 删除 core 的 JavaFX 直连**

- `TaskRunner.runOnFx` → `uiDispatcher.post { ... }`；删除 `javafx.application.Platform` import。
- `SceneManager`/`AlgorithmController` 删除未使用的 JavaFX import。
- `SceneGraph` 删除 `measurements/pendingMeasurePoints/previewPoint/measureSnapPoints`（改由 `MeasureManager` 暴露；`RenderFrameBuilder` 从 `MeasureManager` 读取）。
- `AlgorithmController.addPointCloudResult` 的 `Config.update { showNormals=true }` 改为：

```kotlin
settings.update { it.withDebug(it.debug().toBuilder().showNormals(true).build()) }
EventBus.publish(ShowNormalsRequestedEvent)
```

gui 侧订阅该事件并更新 Config 属性（M8 落地；M4 暂时在 `Config` 里加订阅）。

- [ ] **Step 9: 不单独编译/提交**

SceneObject 已改持 `MeshHandle`，但旧 Renderer/pass 仍引用 `SceneObject`，此刻处于过渡态。直接进入 Task 7；Task 7 完成后统一编译、冒烟、提交。

---

## Task 7: RenderFrameBuilder + 渲染器/passes 改造

**Files:**
- Create: `.../controller/RenderFrameBuilder.kt`
- Modify: `.../view/renderer/Renderer.kt` 及 `pass/`、`post/`、helpers
- Modify: `.../view/ui/viewport/ViewportPanel.kt`（先改成 core 门面调用）
- Delete: `.../view/renderer/LODSelector.kt`（逻辑进 builder）

### 7.1 RenderFrameBuilder

- [ ] **Step 1: 实现 builder**

职责：

```kotlin
class RenderFrameBuilder {
    private val frame = RenderFrame()
    private val itemsByObject = IdentityHashMap<SceneObject, RenderItem>()

    fun build(
        width: Int, height: Int, camera: ArcballCamera,
        sceneGraph: SceneGraph, selected: SceneObject?,
        settings: RenderSettings, lighting: LightingState,
        measure: MeasureManager, grid: GridState,
        suppressOutline: Boolean,
    ): RenderFrame {
        frame.resetFrame()
        // camera: view/proj/position/target/forward/up/right/near/far/fov/ortho/targetDistance
        // lights: ambient + dirs + points（CopyOnWrite 快照）
        // items: getVisibleObjectsInto(reusable); 每个对象取/建 RenderItem，填字段与子网格
        // LOD: distance = |worldPos-camPos|; for each lodDistance if distance < d*radius -> index
        // textures/material: 从 MeshEntry.material 复制到 RenderSubMesh.material
        // overlay: grid params/version、MeasureManager.measurements/pending/preview/snap、
        //          trackball center/radius/show
        // selectedPickId/suppressOutline/frameTimeNanos = System.nanoTime()
        return frame
    }
}
```

- `RenderItem` 复用：在 `SceneObject` 增加 `internal var renderItem: RenderItem?`，或在 builder 的 `IdentityHashMap` 中维护；`SceneObject.dispose` 时移除。
- LOD 选级逻辑与 `LODSelector` 一致：`distance < lodDistances[i] * boundingRadius` 返回 i；否则 `lodDistances.size`。
- 场景网格：`grid.size/step/center` 由 SceneManager 现有 `gridSize/gridStep` 与场景中心决定；`gridVersion` 在模型加载/清空/尺寸变化时递增。

- [ ] **Step 2: ViewportPanel 与 UI 内部访问改为 core 门面**

```kotlin
canvas.addOnRenderEvent {
    val dt = ...
    sceneManager.tick(dt)               // animation/inertia/autoRotate/uploads/GL queue drain
    sceneManager.renderFrame(canvas.width.toInt(), canvas.height.toInt())
    sceneManager.processPendingPick()
}
```

同步修改（这些文件此刻仍在 boot，但已不能访问具体 renderer 内部）：

- `ViewportPanel`：删除 `GlTaskQueue.processPending`、`sceneManager.renderer.render(...)`、`Screenshot.capture`、stats 遍历 `entries`；统计改 `sceneManager.getRenderStats()`，截图改 `sceneManager.captureScreenshot()`。
- `LightingDialog`：`sceneManager.renderer.lightManager` → `sceneManager.lighting`（`LightingState`）。
- `MainMenuBar`：`renderer.envMap.requestLoadHDR` → `sceneManager.loadEnvironmentMap(path)`。
- `InputHandler`：删除 `ShaderManager` import，F5 → `sceneManager.reloadShaders()`。
- `SceneManager` 增加这些门面方法：`tick(dt)`、`renderFrame(w,h)`、`getRenderStats()`、`captureScreenshot()`、`loadEnvironmentMap(path)`、`reloadShaders()`、`processPendingPick()`。
- boot 装配临时更新：`App`/`MainWindow` 创建 `SettingsStore`、`JavaFxUiDispatcher`、`Config.init(store)`、空 `ModelWriterRegistry()`（M6 再填），以及 `view.renderer.Renderer(sceneGraph, camera)`，然后调用新的 `SceneManager.init(...)`。M8 换成 `OpenGlRenderer()`，M12 再最终整理装配。

### 7.2 Renderer 与 pass 映射

- [ ] **Step 3: Renderer 改造**

- `Renderer` 在本阶段必须实现 `api.draw.Renderer` 的**全部方法**：`init/resize/render/dispose`、`createMesh/createLodMesh/destroyMesh/updateSkinnedMesh`、`loadEnvironmentMap/getEnvironmentStatus/reloadShaders`、`requestPick/pollPickId`、`readPixels/getStats/getGpuTasks`。M5 迁移时把它重命名为 `OpenGlRenderer`（或包一层）。
- `render(frame: RenderFrame)`：不再接收 view/proj/camera/selected/suppress 参数。
- 每帧开头 `frame.gpuTasks` 排空、`frame.settings` 读取、光源从 `frame` 更新 `LightManager`、`frame.overlay` 更新 grid/trackball。
- 阴影 pre-pass 使用 `frame.cameraPosition/Target/Forward/Up/Right/Near/Far/Fov/Orthographic/TargetDistance`，不再 import `ArcballCamera`。
- 视锥/遮挡剔除遍历 `frame.items`，用 `RenderItem.bounds`；OcclusionCuller 用 `itemKey` 作为 map key。
- 透明排序按 `item.worldPosition` 距离；不再读 `SceneObject.transform`。
- 选中：`frame.selectedPickId` 对应 item；`frame.suppressOutline`。
- 统计：在 draw 调用处累计 drawCalls/triangles/points，产出 `RenderStats`；`getStats` 返回快照。
- `setOverlayVAOs` 删除；grid 由 `GridHelper` 内部按 `OverlayData.gridVersion` 重建。

- [ ] **Step 4: pass 逐项替换**

| Pass | 旧输入 | 新输入 |
|---|---|---|
| `GeometryPass` | `SceneObject.entries`, `entry.getActiveBuffer()`, `entry.activeLOD=`, `Config`, `LightManager` | `frame.items` → `item.subMeshes` → `sub.getActiveMesh()`；`sub.material`；`frame.settings`；`frame.lights` |
| `PBRPass` | 同上 + `EnvironmentMap`/`ShadowMap` 内部 | 同上；`frame.settings`、`frame.lights`；env/shadow 仍是 renderer 内部 |
| `OutlinePass` | `SceneObject`, `entry.buffer` | `frame.items`，按 `selectedPickId` 匹配，`sub.baseMesh` |
| `WireframePass` | `SceneObject` list, `entry.buffer` | `frame.items`，`sub.baseMesh` |
| `NormalPass` | `SceneObject` list, `entry.buffer`, Config | `frame.items`，`sub.baseMesh`，`frame.settings` |
| `OverlayPass` | `SceneObject.boundingBoxVao`, grid/axes VAO, `SceneGraph` measurement | `frame.items.bounds`、`OverlayData.grid*`、`frame.overlay.measurements`；axes 按 settings（当前 AxisHelper 死代码，可不画） |
| `ShadowMap` | `SceneObject` list, `entry.buffer` | `frame.items`，`sub.baseMesh` |
| `FrustumCuller` | `SceneObject.model.boundingBox`/transform | `frame.items.bounds`/`modelMatrix` |
| `OcclusionCuller` | `SceneObject.boundingBoxVao` | `frame.items.bounds` + 共享 bbox 线框代理；map key=`itemKey` |
| `GpuPicker` | `SceneObject` list, `entry.buffer`, pickId | `frame.items`，`sub.baseMesh`，`item.pickId`；只返回 id，映射在 core；建议由 `Renderer.requestPick/pollPickId` 持有最后一次 `RenderFrame`，M5 随 renderer 迁移 |
| `TrackballRenderer` | `SceneObject.modelCenter/boundingRadius/scale` | `frame.overlay.trackball*` 或选中 item 的 center/radius/scaleX |
| `MeasureRenderer` | `Measurement`, `SnapPoint` | `frame.overlay.measurements/pending/preview/snap`；`frame.frameTimeNanos` 淡出 |
| `GridHelper` | `SceneManager` 注入 VAO | renderer 内部；按 `overlay.gridVersion` 重建 |
| `PostProcessPipeline`/effects | `Config` | `frame.settings` |
| `EnvironmentMap` | 外部 `requestLoadHDR` | `Renderer.loadEnvironmentMap` + status |
| `LODSelector` | SceneObject/Config | 删除；LOD 已在 builder 计算 |

- [ ] **Step 5: 删除死代码引用**

- `Renderer.kt` 删除 `rotationViewMatrix` 参数、`setOverlayVAOs`、`modelCenter/trackballRadius` 字段与 `translation gizmo` 注释块。
- 暂不删除文件，M5 统一删除 `TranslationGizmo/NavGizmo/AxisHelper/UniformBuffer`。

- [ ] **Step 6: 编译与冒烟**

```bash
mvn -q -DskipTests compile
```

Expected: BUILD SUCCESS，且 `grep -rn "activeLOD" fxgl3d-boot/src/main/kotlin` 无写入点（只允许读 RenderSubMesh.selectedLodIndex）。

- [ ] **Step 7: 提交**

```bash
git add fxgl3d-boot
git commit -m "渲染器改为消费 RenderFrame，补齐 LOD 与叠加层契约"
```

---

## Task 8: 迁出 draw-opengl（M5）

**Files:**
- Create: `fxgl3d-draw-opengl/pom.xml`
- Move: `fxgl3d-boot/src/main/kotlin/.../graphics/` → `fxgl3d-draw-opengl/src/main/kotlin/.../draw/opengl/graphics/`
- Move: `fxgl3d-boot/src/main/kotlin/.../view/renderer/` → `.../draw/opengl/`
- Move: `util/GpuPicker.kt`、`Screenshot.kt`、`GlTaskQueue.kt` → `.../draw/opengl/`
- Move: `src/main/resources/shaders/` → draw-opengl resources
- Modify: 根 `pom.xml`、`fxgl3d-boot/pom.xml`、`App.kt`/`MainWindow` 装配

- [ ] **Step 1: 创建 draw-opengl 模块 pom**

复制 foundation 模块 pom，替换 artifactId 为 `fxgl3d-draw-opengl`，依赖：

```xml
<dependency>com.bingbaihanji:fxgl3d-api:${project.version}</dependency>
<dependency>com.bingbaihanji:fxgl3d-foundation:${project.version}</dependency>
<dependency>org.lwjgl:lwjgl</dependency>
<dependency>org.lwjgl:lwjgl:natives-windows</dependency>
<dependency>org.lwjgl:lwjgl-opengl</dependency>
<dependency>org.lwjgl:lwjgl-opengl:natives-windows</dependency>
<dependency>org.lwjgl:lwjgl-stb</dependency>
<dependency>org.lwjgl:lwjgl-stb:natives-windows</dependency>
<dependency>org.lwjgl:lwjgl-tinyexr</dependency>
<dependency>org.lwjgl:lwjgl-tinyexr:natives-windows</dependency>
<dependency>org.slf4j:slf4j-api</dependency>
```

- [ ] **Step 2: 迁入文件并改包名**

```bash
mkdir -p fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/graphics fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl/graphics
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/* fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl/
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/util/GpuPicker.kt fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl/GpuPicker.kt
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/util/Screenshot.kt fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl/Screenshot.kt
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/util/GlTaskQueue.kt fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl/GlTaskQueue.kt
git mv fxgl3d-boot/src/main/resources/shaders fxgl3d-draw-opengl/src/main/resources/shaders
```

批量替换包名：`com.bingbaihanji.fxgl3d.view.renderer` → `com.bingbaihanji.fxgl3d.draw.opengl`；`com.bingbaihanji.fxgl3d.graphics` → `...draw.opengl.graphics`。注意 `draw/opengl/**` 内不能出现 `controller`、`view.ui`、`loader`、`util.Config` import。

- [ ] **Step 3: 实现 `OpenGlRenderer`**

新建 `OpenGlRenderer.kt`，实现 `api.draw.Renderer`：

- `init()`：初始化 `ShaderManager`、passes、`PostProcessPipeline`、`EnvironmentMap`、`GridHelper`、`GpuPicker`。
- `render(frame)`：`frame.gpuTasks` 排空 → 更新 `LightManager`（frame lights）→ 背景/天空盒 → 阴影 pre-pass（frame camera 数据）→ 剔除 → 不透明/透明 pass → overlay/post → 统计。
- `createMesh`：`GPUBuffer`（`GPUBuffer : MeshHandle`）。
- `createLodMesh(data, base)`：`data.vertices == null` 时共享 `base.vbo`；否则新 buffer。
- `destroyMesh` / `updateSkinnedMesh`：调用 `GPUBuffer` 的 dispose / `glBufferSubData`。
- `loadEnvironmentMap` / `getEnvironmentStatus` / `reloadShaders`。
- `requestPick` / `pollPickId`：委托 `GpuPicker`。
- `readPixels`：`Screenshot` 的 readPixels 部分，返回 `ImageData`。
- `getStats`：由 pass 计数汇总。
- `getGpuTasks`：返回 `GlTaskQueue` 的适配器。

- `GPUBuffer` 类声明改为 `class GPUBuffer(...) : Disposable, MeshHandle`；`TextureLayout`/`VertexLayout` 保留在 graphics。
- 纹理缓存不能再是"只增不减"：`MaterialTextures` 按路径引用计数，`destroyMesh` 时释放该 mesh 最近一次渲染用到的纹理（renderer 维护 handle→path 集合）；至少保证反复加载/卸载模型不会持续增长 VRAM。
- `EnvironmentMap` 的 `ShaderManager` import 改为同模块。
- `OverlayPass` 的 axes 由于 `AxisHelper` 死代码，暂时保持不画；`showCoordinateAxes` 不生效（与现状一致）。

- [ ] **Step 4: 删除死代码（核对无引用后）**

```bash
git rm .../draw/opengl/TranslationGizmo.kt
git rm .../draw/opengl/NavGizmo.kt
git rm .../draw/opengl/AxisHelper.kt
git rm .../draw/opengl/UniformBuffer.kt
```

删除前先 `grep -rn "TranslationGizmo\|NavGizmo\|AxisHelper\|UniformBuffer" fxgl3d-boot/src/main/kotlin fxgl3d-draw-opengl/src/main/kotlin`，确认只剩自身定义；`Renderer` 中已无调用。

- [ ] **Step 5: 注册模块并装配**

根 `pom.xml` 增加 `<module>fxgl3d-draw-opengl</module>`；boot 增加依赖。`App.kt`/`MainWindow` 暂时创建 `OpenGlRenderer()` 并传给 `SceneManager.init(...)`（M9 再整理装配）。

- [ ] **Step 6: 编译与冒烟**

```bash
mvn -q -DskipTests compile
mvn -q -DskipTests package
```

Expected: BUILD SUCCESS；启动后窗口、PBR/线框/后处理正常。

- [ ] **Step 7: 提交**

```bash
git add pom.xml fxgl3d-draw-opengl fxgl3d-boot
git commit -m "迁出 OpenGL 渲染后端，draw 层实现渲染契约"
```

---

## Task 9: 迁出 analysis（M6）

**Files:**
- Create: `fxgl3d-analysis/pom.xml`
- Move: `fxgl3d-boot/src/main/kotlin/.../loader/` → `fxgl3d-analysis/src/main/kotlin/.../loader/`
- Move: loader 测试与 `src/test/resources/models/`
- Create: `.../loader/LoaderRegistryFactory.kt`
- Modify: `GltfLoader`、writers、boot 装配

- [ ] **Step 1: 创建模块 pom**

依赖：foundation、api、Kotlin stdlib、JOML、LWJGL core/assimp + natives-windows、slf4j-api、JUnit（test）。

- [ ] **Step 2: 迁入 loader 与测试**

```bash
mkdir -p fxgl3d-analysis/src/main/kotlin/com/bingbaihanji/fxgl3d
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/loader fxgl3d-analysis/src/main/kotlin/com/bingbaihanji/fxgl3d/loader
mkdir -p fxgl3d-analysis/src/test/kotlin/com/bingbaihanji/fxgl3d
git mv fxgl3d-boot/src/test/kotlin/com/bingbaihanji/fxgl3d/loader fxgl3d-analysis/src/test/kotlin/com/bingbaihanji/fxgl3d/loader
mkdir -p fxgl3d-analysis/src/test/resources
git mv fxgl3d-boot/src/test/resources/models fxgl3d-analysis/src/test/resources/models
```

- [ ] **Step 3: 实现 Java SPI**

- `ModelLoader`/`ModelWriter`/`ModelInfo`/异常使用 api 类型；删除 loader 内重复定义。
- `GltfLoader`：`override fun getExtensions(): List<String>`；`load` 返回 `LoadedModel`（含 animations/skinningData/boneToNode）；删除 `lastAnimations/lastSkinData/lastBoneToNode` 字段。
- `ObjLoader`/`StlLoader`/`PlyLoader`/`PcdLoader`：`load` 返回 `LoadedModel.of(model)`。
- `ObjWriter`/`StlWriter`：实现 `ModelWriter.getExtension()` 与两个 `write` 重载。
- `LoaderRegistryFactory.createDefault()`：

```kotlin
object LoaderRegistryFactory {
    fun create(): LoaderRegistry {
        val r = LoaderRegistry()
        r.register(GltfLoader()); r.register(ObjLoader())
        r.register(StlLoader()); r.register(PlyLoader()); r.register(PcdLoader())
        return r
    }
}
```

- 新增 `ModelWriterRegistry`（api，Java 通用注册表）与 analysis 的 `WriterRegistryFactory`，注册 `ObjWriter/StlWriter`；core 通过注入的 writer registry 导出。

`api/loader/ModelWriterRegistry.java`：

```java
package com.bingbaihanji.fxgl3d.api.loader;

import com.bingbaihanji.fxgl3d.model.Model;
import com.bingbaihanji.fxgl3d.model.Transform;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ModelWriterRegistry {
    private final Map<String, ModelWriter> writers = new HashMap<>();

    public void register(ModelWriter writer) {
        writers.put(normalize(writer.getExtension()), writer);
    }

    public List<String> getSupportedExtensions() {
        return new ArrayList<>(writers.keySet());
    }

    public void write(Model model, Transform transform, String path) {
        String name = new java.io.File(path).getName();
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 ? name.substring(dot + 1) : "";
        ModelWriter writer = writers.get(normalize(ext));
        if (writer == null) throw new UnsupportedFormatException(ext);
        writer.write(model, transform, path);
    }

    private String normalize(String ext) {
        String lower = ext.toLowerCase();
        return lower.startsWith(".") ? lower : "." + lower;
    }
}
```

- [ ] **Step 4: 注册模块与 boot 依赖**

根 pom 增加 `<module>fxgl3d-analysis</module>`；boot 依赖 analysis。`App.kt` 改用 `LoaderRegistryFactory.create()`。

- [ ] **Step 5: 编译与测试**

```bash
mvn -q -DskipTests compile
mvn -q -pl fxgl3d-analysis test
```

Expected: BUILD SUCCESS。

- [ ] **Step 6: 提交**

```bash
git add pom.xml fxgl3d-analysis fxgl3d-boot
git commit -m "迁出 analysis 模块，加载器通过 Java SPI 接入"
```

---

## Task 10: 迁出 core（M7）

**Files:**
- Create: `fxgl3d-core/pom.xml`
- Move: `fxgl3d-boot/src/main/kotlin/.../controller/` → `fxgl3d-core/src/main/kotlin/.../core/`
- Move: `.../scene/project/` → `.../core/project/`
- Move: `.../transformed/` → `.../core/transformed/`
- Move: `util/RayPicker.kt` → `.../core/interaction/RayPicker.kt`
- Move: `SettingsStore.kt`、`LightingState.kt`、`RenderFrameBuilder.kt`（已在 controller 内，随迁）
- Move: `TaskRunnerTest`、`ProjectFileTest`
- Modify: `EventBus`（foundation）删除 `subscribeUI`，gui 侧新增适配器
- Modify: boot 中所有 `controller.*` import → `core.*`

- [ ] **Step 1: 创建 core 模块 pom**

依赖：api、foundation、algorithm、JOML、Gson、slf4j-api、JUnit（test）。不依赖 JavaFX/LWJGL/analysis/draw-opengl/gui。

- [ ] **Step 2: 迁入并改包名**

```bash
mkdir -p fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/controller/* fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/scene/project fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/project
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/transformed fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/transformed
# RayPicker.cpp? 实际为 RayPicker.kt
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/util/RayPicker.kt fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/interaction/RayPicker.kt
```

批量替换：`com.bingbaihanji.fxgl3d.controller` → `com.bingbaihanji.fxgl3d.core`；`com.bingbaihanji.fxgl3d.scene.project` → `...core.project`；`com.bingbaihanji.fxgl3d.transformed` → `...core.transformed`；`RayPicker` 包名改为 `core.interaction`。同步修改 boot 中 `view.ui` 的 import。

`bridge/` 下的 `RenderSettingsMapper.kt`、`JavaFxUiDispatcher.kt`、`EventBusUiAdapter.kt` **不随 controller 迁移**，M8 再迁入 gui。测试文件同步改包名：`controller/TaskRunnerTest.kt` → `core/TaskRunnerTest.kt`；`scene/project/ProjectFileTest.kt` → `core/project/ProjectFileTest.kt`，并把测试迁到 `fxgl3d-core/src/test/kotlin`。

- [ ] **Step 3: 清理 core 的框架依赖**

- `TaskRunner`：`uiDispatcher` 由 `SceneManager.init` 注入；删除 `javafx.application.Platform`。
- `SceneManager`：删除 `Config` import；`lodEnabled` 读 `settings.current().pipeline().isLodEnabled()`；`showNormals` 用 `settings.update` + `EventBus.publish(ShowNormalsRequestedEvent)`。补齐门面方法：`supportedExtensions()`、`exportModel(obj, path, format)`、`tick(dt)`、`renderFrame(w,h)`、`getRenderStats()`、`captureScreenshot()`、`loadEnvironmentMap(path)`、`reloadShaders()`。
- `captureScreenshot` 改为返回 `ImageData?`；把 PNG 编码从 `SceneManager` 移到 `bridge/ScreenshotSaver.kt`（M8 再迁 gui），core 不 import `java.awt`/`javax.imageio`。
- `SceneGraph`：确认已删除 measurement 字段；`MeasureManager` 提供测量/预览/吸附数据。
- `EventBus`（foundation）：删除 `subscribeUI`（JavaFX），只保留纯发布/订阅。所有 UI 调用改走 `bridge/EventBusUiAdapter`（已在 Task 2 创建，使用 `EventBus.subscribe` + `Platform.runLater`）。
- `ProjectFile`：留在 core，使用 Gson（纯 JVM，可接受）；不依赖 UI。
- `AlgorithmController`：删除 `GltfLoader`/`LoaderRegistry`/`Renderer`/`javafx.Platform` 等未使用 import；`TaskRunner.runOnFx` 走 dispatcher。
- `CommandHistory`、`AnimationPlayer`、`GizmoController`、`MeasureManager`、`ArcballCamera`、`SceneGraph`、`ModelImporter` 保持 object 单例（与项目现有模式一致），依赖通过 `SceneManager.init` 注入。
- `RenderSettingsMapper`/`Config`/`FileDialog`/`bridge/*` **不迁入** core；它们留在 boot（M8 迁 gui）。

- [ ] **Step 4: 注册模块与 boot 依赖**

根 pom 增加 `<module>fxgl3d-core</module>`；boot 依赖 core；把 boot 中 corpus 相关源文件删除（已在 M7 迁出）。

- [ ] **Step 5: 边界检查**

```bash
grep -rn "import javafx\|import org.lwjgl\|com.bingbaihanji.fxgl3d.draw.opengl\|com.bingbaihanji.fxgl3d.analysis\|com.bingbaihanji.fxgl3d.gui" fxgl3d-core/src/main/kotlin
```

Expected: 无输出。

- [ ] **Step 6: 编译与测试**

```bash
mvn -q -DskipTests compile
mvn -q -pl fxgl3d-core test
```

Expected: BUILD SUCCESS。

- [ ] **Step 7: 提交**

```bash
git add pom.xml fxgl3d-core fxgl3d-foundation fxgl3d-boot
git commit -m "迁出 core 模块，场景与交互不再依赖 JavaFX/GL"
```

---

## Task 11: 迁出 gui（M8）

**Files:**
- Create: `fxgl3d-gui/pom.xml`
- Move: `fxgl3d-boot/src/main/kotlin/.../view/ui/` → `fxgl3d-gui/src/main/kotlin/.../gui/`
- Move: `fxgl3d-boot/src/main/java/com/bingbaihanji/windows/` → `fxgl3d-gui/src/main/java/com/bingbaihanji/windows/`
- Move: `util/FileDialog.kt`、`util/Config.kt` → gui
- Move: `bridge/RenderSettingsMapper.kt`、`bridge/JavaFxUiDispatcher.kt`、`bridge/EventBusUiAdapter.kt` → gui
- Move: `src/test/java/com/bingbaihanji/fxgl3d/code/`（ByteBuddy 示例）→ gui test
- Move: `resources/styles/`、`resources/icon/` → gui resources
- Modify: all UI code imports and renderer/loader accesses
- Modify: boot 装配

- [ ] **Step 1: 创建 gui 模块 pom**

依赖：core、api、JavaFX base/graphics/controls/fxml/media/swing（含 win classifier）、OpenGLFX-LWJGL、ByteBuddy + ByteBuddy-Agent、JNA + JNA-Platform、slf4j-api。

- [ ] **Step 2: 迁入并改包名**

```bash
mkdir -p fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/* fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui/
mkdir -p fxgl3d-gui/src/main/java/com/bingbaihanji
git mv fxgl3d-boot/src/main/java/com/bingbaihanji/windows fxgl3d-gui/src/main/java/com/bingbaihanji/windows
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/util/FileDialog.kt fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui/util/FileDialog.kt
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui/settings/Config.kt
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/bridge/RenderSettingsMapper.kt fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui/settings/RenderSettingsMapper.kt
mkdir -p fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui/platform
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/bridge/JavaFxUiDispatcher.kt fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui/platform/JavaFxUiDispatcher.kt
git mv fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/bridge/EventBusUiAdapter.kt fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui/platform/EventBusUiAdapter.kt
mkdir -p fxgl3d-gui/src/test/java/com/bingbaihanji/fxgl3d
git mv fxgl3d-boot/src/test/java/com/bingbaihanji/fxgl3d/code fxgl3d-gui/src/test/java/com/bingbaihanji/fxgl3d/code
git mv fxgl3d-boot/src/main/resources/styles fxgl3d-gui/src/main/resources/styles
git mv fxgl3d-boot/src/main/resources/icon fxgl3d-gui/src/main/resources/icon
```

替换 `com.bingbaihanji.fxgl3d.view.ui` → `com.bingbaihanji.fxgl3d.gui`；`util.FileDialog`/`util.Config` → gui 包。

- [ ] **Step 3: 斩断 gui 对 renderer/loader/GL 的直接依赖**

| 位置 | 改法 |
|---|---|
| `MainWindow` | 删除 `loaderRegistry` 参数与空 `LoaderRegistry()` 默认；改为接收 `SceneManager`（core）；拖拽/文件过滤器用 `sceneManager.supportedExtensions()` |
| `MainWindow` / `App` | 删除 `SceneManager.also { it.init(...) }`；初始化移到 boot |
| `ViewportPanel` | 删除 `GlTaskQueue.processPending`、`renderer.render(...)`、`Screenshot.capture`、`sceneGraph/entries` 统计；改 `sceneManager.tick(dt)` + `renderFrame(w,h)` + `processPendingPick()` + `getRenderStats()` |
| `InputHandler` | 删除 `ShaderManager` import；F5 → `sceneManager.reloadShaders()`；截图 → `sceneManager.captureScreenshot()` + gui 保存；Config 用 gui adapter |
| `LightingDialog` | `sceneManager.renderer.lightManager` → `sceneManager.lighting`；通过 `LightingState` 快照编辑 |
| `MainMenuBar` | HDR → `sceneManager.loadEnvironmentMap(path)`；导出 → `sceneManager.exportModel(...)`；删除 `ObjWriter/StlWriter` import |
| `TextureViewer/TextureSlot/TextureInfoPanel` | 删除 `graphics.Texture`/`gpuTexture.id`；用 `MeshEntry.texturePaths` + JavaFX `Image` 预览；无路径时显示占位。新增 `gui/texture/TexturePreviewLoader.kt` 按路径加载 Image |
| 截图 | 新增 `gui/util/ScreenshotSaver.kt`：`ImageData`（RGBA ByteBuffer）→ `BufferedImage` → `ImageIO.write(png)`；`InputHandler` 只负责选路径，捕获走 `sceneManager.captureScreenshot()` |
| `GPUProfiler` | 保留 JavaFX 窗口；`GpuStatsEvent` 改由 gui `EventBusUiAdapter` 派发；统计字段来自 `RenderStats` |
| `StatsOverlay` | 读 `RenderStats`，不再遍历 `entries` |
| `MainWindow`/panels | 仍可使用 core 的 `SceneManager`/`SceneObject`（gui → core 允许）；不引入额外 facade 接口，避免过度设计 |

- [ ] **Step 4: Config 适配器**

- `Config` 保留原有 26 个 JavaFX 属性与 `update`，作为 UI 状态；
- `Config.update` 通过 `RenderSettingsMapper` 写入 core `SettingsStore`；
- `Config` 订阅 `ShowNormalsRequestedEvent`（gui `EventBusUiAdapter`），调用 `update` 同步 UI 属性；
- `RenderSettingsMapper` 将 `javafx.scene.paint.Color` → `Rgba`。

- [ ] **Step 5: EventBus UI 适配器**

在 gui 新建 `EventBusUiAdapter`：

```kotlin
object EventBusUiAdapter {
    fun <T : Any> subscribeUI(type: KClass<T>, handler: (T) -> Unit): EventBus.Subscription =
        EventBus.subscribe(type) { event -> Platform.runLater { handler(event) } }
}
```

把所有 UI 的 `EventBus.subscribeUI` 调用改为 `EventBusUiAdapter.subscribeUI`。

- [ ] **Step 6: 注册模块与 boot 依赖**

根 pom 增加 `<module>fxgl3d-gui</module>`；boot 依赖 gui；`App.kt` 暂时保留在 boot，import `gui.MainWindow`。

- [ ] **Step 7: 编译与冒烟**

```bash
mvn -q -DskipTests compile
mvn -q -DskipTests package
```

Expected: BUILD SUCCESS；启动、加载、交互、截图、光照、纹理查看器正常。

- [ ] **Step 8: 提交**

```bash
git add pom.xml fxgl3d-gui fxgl3d-boot
git commit -m "迁出 gui 模块，JavaFX 访问收敛到界面层"
```

---

## Task 12: boot 收尾 + 边界检查 + 文档（M9）

**Files:**
- Modify: `fxgl3d-boot/src/main/kotlin/com/bingbaihanji/fxgl3d/App.kt`
- Delete: boot 中残留的旧源码（除 `App.kt`/装配类/`logback.xml`）
- Create: `scripts/check-architecture.sh`
- Modify: `CLAUDE.md`、本 spec 状态

- [ ] **Step 1: boot 只保留入口与装配**

`App.start`：

```kotlin
override fun start(stage: Stage) {
    FxWindowFactory.register()
    val loaderRegistry = LoaderRegistryFactory.create()
    val writerRegistry = WriterRegistryFactory.create()
    val camera = ArcballCamera().also { it.init() }
    val renderer = OpenGlRenderer()
    val settings = SettingsStore()
    val dispatcher = JavaFxUiDispatcher()
    Config.init(settings)
    SceneManager.init(loaderRegistry, writerRegistry, camera, renderer, dispatcher, settings)
    val mainWindow = MainWindow(stage, SceneManager)
    ...
}
```

- `App.kt` 包名保持 `com.bingbaihanji.fxgl3d`，主类 `AppKt` 不变。
- 删除 boot 中所有已迁出的源文件；boot 只依赖 gui/core/analysis/draw-opengl/api/foundation + logback。

- [ ] **Step 2: 边界检查脚本**

`scripts/check-architecture.sh`：

```bash
#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
fail=0

check() {
  local module="$1"; shift
  local pattern="$1"; shift
  if grep -RInE "$pattern" "$ROOT/$module/src" 2>/dev/null; then
    echo "ARCHITECTURE VIOLATION in $module: $pattern" >&2
    fail=1
  fi
}

check fxgl3d-foundation 'import (javafx|org\.lwjgl|com\.huskerdev)'
check fxgl3d-algorithm  'import (javafx|org\.lwjgl|com\.huskerdev)'
check fxgl3d-api        'import (javafx|org\.lwjgl|com\.huskerdev|com\.google\.gson)'
check fxgl3d-core       'import (javafx|org\.lwjgl|com\.huskerdev|com\.bingbaihanji\.fxgl3d\.(draw|analysis|gui))'
check fxgl3d-draw-opengl 'import com\.bingbaihanji\.fxgl3d\.(core|analysis|gui)'
check fxgl3d-analysis   'import (javafx|com\.bingbaihanji\.fxgl3d\.(core|gui|algorithm))'
check fxgl3d-gui        'import com\.bingbaihanji\.fxgl3d\.(draw\.opengl|analysis)'

exit "$fail"
```

按实际 import 形式调整正则；Windows Git Bash 可用。运行：

```bash
bash scripts/check-architecture.sh
```

Expected: 无输出、exit 0。

- [ ] **Step 3: 更新 CLAUDE.md**

- 构建命令改为：`mvn -pl fxgl3d-boot -am package` / 根 `mvn package`；
- 架构章节替换为 8 模块图与依赖规则；
- 入口仍是 `com.bingbaihanji.fxgl3d.AppKt`；
- 补充"api 模块纯 Java、core 零 JavaFX/LWJGL、analysis 输入适配器"约定。

- [ ] **Step 4: 全量验证**

```bash
mvn -q clean package
mvn -q test
bash scripts/check-architecture.sh
java -jar bin/fxgl3d-1.0-SNAPSHOT.jar
```

Expected: 构建成功、现有测试通过、边界脚本 exit 0、应用启动正常。功能冒烟按 spec 第 12.3 节人工执行。

- [ ] **Step 5: 提交**

```bash
git add pom.xml fxgl3d-boot scripts CLAUDE.md docs/superpowers/specs/2026-12-05-layered-modular-architecture-design.md
git commit -m "完成分层模块化重构，收敛依赖与构建说明"
```

---

## 最终自审清单

- [ ] `mvn clean package` 成功；`bin/fxgl3d-1.0-SNAPSHOT.jar` 可启动。
- [ ] `bash scripts/check-architecture.sh` exit 0。
- [ ] `fxgl3d-api` 无 Kotlin 源文件；无 JavaFX/LWJGL/Gson import。
- [ ] `fxgl3d-core` 无 JavaFX/LWJGL/draw-opengl/analysis/gui import。
- [ ] `fxgl3d-draw-opengl` 无 core/gui/analysis import。
- [ ] `fxgl3d-analysis` 无 core/gui/algorithm/JavaFX import。
- [ ] `fxgl3d-gui` 无 draw.opengl/analysis import。
- [ ] 现有测试（loader/method/model/controller/project）全部迁移并 `mvn test` 通过。
- [ ] `activeLOD` 不再跨边界写入；LOD 由 core 的 `selectedLodIndex` 决定。
- [ ] `RenderFrameBuilder` 复用的 `RenderItem`/列表无每帧大量分配。
- [ ] 截图、HDR 加载、光照编辑、纹理查看器、拖拽打开、导出 OBJ/STL、项目存取、F5 着色器重载均正常。

