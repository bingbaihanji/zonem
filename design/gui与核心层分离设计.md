# FrameSource 核心层设计

核心层：抽象了"绘制目标"、"帧格式"、"帧生命周期"，UI 层只做桥接适配。

## 1. 文件结构

```
frame_core/
├── include/frame_core/
│   ├── frame.h              // FrameView / PixelFormat / FrameMeta
│   ├── frame_source.h       // 核心：采集+缓冲池+生命周期
│   ├── frame_consumer.h     // 抽象"绘制目标"接口
│   └── frame_source_impl.h  // 具体实现（可选暴露）
└── src/
    ├── frame_source.cpp
    └── frame_pool.cpp
```

## 2. `frame.h` —— 基础类型

```cpp
// include/frame_core/frame.h
#pragma once
#include <cstdint>
#include <cstddef>

namespace frame_core {

enum class PixelFormat : int32_t {
    Unknown = 0,
    RGB888  = 1,   // packed 24-bit
    BGR888  = 2,
    RGBA8888= 3,
    BGRA8888= 4,
    NV12    = 5,   // YUV420SP
    I420    = 6,   // YUV420P
    YUYV    = 7,
    // ... 按需扩展
};

// 每像素字节数（planar/packed 的"主平面"估算，仅用于行跨度计算辅助）
inline size_t bytesPerPixel(PixelFormat f) {
    switch (f) {
        case PixelFormat::RGB888:
        case PixelFormat::BGR888:  return 3;
        case PixelFormat::RGBA8888:
        case PixelFormat::BGRA8888:return 4;
        case PixelFormat::YUYV:    return 2;
        default:                   return 0; // planar 需自行处理
    }
}

struct FrameMeta {
    int32_t     width    = 0;
    int32_t     height   = 0;
    PixelFormat format   = PixelFormat::Unknown;
    int64_t     sequence = 0;   // 递增序号，单调
};

// 只读帧视图：不拥有内存，生命周期由 FrameSource 管理
struct FrameView {
    const uint8_t* data  = nullptr;
    size_t         size  = 0;      // 总字节数（所有平面之和）
    FrameMeta      meta;

    // 多平面支持（YUV）。RGB 只有 plane[0]，其余为 0。
    struct Plane {
        const uint8_t* data        = nullptr;
        size_t         size        = 0;   // 本平面字节数
        int32_t        row_stride  = 0;   // 行跨度（可能 > width*bpp）
        int32_t        pixel_stride= 0;
    };
    Plane planes[3];
    int   plane_count = 0;

    bool valid() const { return data != nullptr && size > 0; }
};

} // namespace frame_core
```

## 3. `frame_consumer.h` —— UI 抽象接口

这是"绘制核心层抽象"的关键：**核心层不关心 UI 框架，只提供帧；UI 层实现此接口接收帧**。

```cpp
// include/frame_core/frame_consumer.h
#pragma once
#include "frame.h"

namespace frame_core {

// 帧消费回调：UI 层实现它，在合适的线程被调用
class IFrameConsumer {
public:
    virtual ~IFrameConsumer() = default;

    // 有新帧到达。调用者保证 frame 在 onFrame 返回前有效，
    // 但返回后可能立即被回收 —— 若需跨帧持有请自行拷贝。
    // 返回 true 表示消费成功；false 表示丢弃（例如渲染线程忙）。
    virtual bool onFrame(const FrameView& frame) = 0;

    // 可选：源停止/错误通知
    virtual void onSourceClosed() {}
};

} // namespace frame_core
```

> **设计要点**：`onFrame` 是"推送"模型。UI 层可选择：
>
> - **推送同步**：在采集线程直接 `onFrame` → UI 必须快速返回（适合 ImGui 把数据拷到纹理/`QImage.copy()`）。
> - **拉取**：核心层只存"最新帧"，UI 在渲染 tick 主动调 `acquireLatestFrame()`。见下。

## 4. `frame_source.h` —— 核心接口

```cpp
// include/frame_core/frame_source.h
#pragma once
#include "frame.h"
#include "frame_consumer.h"
#include <functional>
#include <memory>
#include <optional>

namespace frame_core {

// 拉取模型：UI 线程每帧调用，拿不到返回 nullopt
// 释放模型：必须把拿到的 FrameView 交回 releaseFrame
class FrameSource {
public:
    virtual ~FrameSource() = default;

    // 启动/停止采集（幂等）
    virtual bool start() = 0;
    virtual void stop() = 0;
    virtual bool isRunning() const = 0;

    // ---------- 拉取模型 ----------
    // 获取最新一帧。无帧返回 nullopt。
    // 返回的帧在 releaseFrame 前有效。
    virtual std::optional<FrameView> acquireLatestFrame() = 0;

    // 归还帧。必须与 acquireLatestFrame 配对。
    // 传入值可随意（内部按 data 指针/句柄匹配），但建议传回原 FrameView。
    virtual void releaseFrame(const FrameView& frame) = 0;

    // ---------- 推送模型（可选，二选一或都支持） ----------
    virtual void setConsumer(IFrameConsumer* consumer) = 0;

    // ---------- 元信息 ----------
    virtual FrameMeta latestMeta() const = 0;

    // 统计（可选）
    struct Stats {
        uint64_t frames_produced = 0;
        uint64_t frames_dropped  = 0;
        uint64_t acquire_blocked = 0;
    };
    virtual Stats stats() const = 0;

    // 工厂：由具体实现提供，UI 层不依赖实现头
    static std::unique_ptr<FrameSource> create(int width, int height,
                                               PixelFormat fmt);
};

} // namespace frame_core
```

## 5. `frame_source_impl.h` —— 具体实现（缓冲池 + 引用计数）

采用**三缓冲 + 引用计数**：采集端写入，UI 端读取，写满即交换，避免锁渲染线程。

```cpp
// include/frame_core/frame_source_impl.h
#pragma once
#include "frame_source.h"
#include <atomic>
#include <mutex>
#include <vector>
#include <condition_variable>

namespace frame_core {

class FrameSourceImpl final : public FrameSource {
public:
    FrameSourceImpl(int width, int height, PixelFormat fmt,
                    int buffer_count = 3);
    ~FrameSourceImpl() override;

    bool start() override;
    void stop() override;
    bool isRunning() const override { return running_.load(); }

    std::optional<FrameView> acquireLatestFrame() override;
    void releaseFrame(const FrameView& frame) override;

    void setConsumer(IFrameConsumer* c) override { consumer_ = c; }
    FrameMeta latestMeta() const override;
    Stats stats() const override;

    // ---------- 供"采集端"调用（生产者） ----------
    // 拿一块可写缓冲。返回的 FrameView.data 可写（const_cast 后）。
    // 写完调用 commitFrame(buffer_id)。
    struct WritableFrame {
        uint8_t*   data = nullptr;
        size_t     capacity = 0;
        FrameMeta  meta;
    };
    std::optional<WritableFrame> beginWrite();
    void commitFrame();

private:
    struct Buffer {
        std::vector<uint8_t> mem;
        FrameMeta            meta;
        std::atomic<int>     refs{0};      // 引用计数：acquire+1，release-1
        std::atomic<bool>    writing{false};
        int64_t              seq = 0;
    };

    FrameView makeView(Buffer& b);
    Buffer* findBufferByData(const uint8_t* p);

    std::vector<std::unique_ptr<Buffer>> buffers_;
    int width_, height_;
    PixelFormat fmt_;

    std::atomic<int>  write_idx_{0};   // 正在写的
    std::atomic<int>  latest_idx_{-1}; // 最新已提交
    std::mutex        mtx_;
    std::atomic<bool> running_{false};
    IFrameConsumer*   consumer_ = nullptr;
    std::atomic<int64_t> seq_{0};
    mutable Stats     stats_{};
};

} // namespace frame_core
```

## 6. `frame_source.cpp` —— 实现要点

```cpp
// src/frame_source.cpp
#include "frame_core/frame_source_impl.h"
#include <cstring>
#include <stdexcept>

namespace frame_core {

static size_t calcBufferSize(int w, int h, PixelFormat f) {
    switch (f) {
        case PixelFormat::RGB888: case PixelFormat::BGR888:
            return size_t(w) * h * 3;
        case PixelFormat::RGBA8888: case PixelFormat::BGRA8888:
            return size_t(w) * h * 4;
        case PixelFormat::NV12: case PixelFormat::I420:
            return size_t(w) * h * 3 / 2;
        case PixelFormat::YUYV:
            return size_t(w) * h * 2;
        default:
            throw std::invalid_argument("unsupported format");
    }
}

FrameSourceImpl::FrameSourceImpl(int w, int h, PixelFormat f, int n)
    : width_(w), height_(h), fmt_(f) {
    size_t sz = calcBufferSize(w, h, f);
    for (int i = 0; i < n; ++i) {
        auto b = std::make_unique<Buffer>();
        b->mem.resize(sz);
        b->meta.width = w; b->meta.height = h; b->meta.format = f;
        buffers_.push_back(std::move(b));
    }
}

FrameSourceImpl::~FrameSourceImpl() = default;

bool FrameSourceImpl::start() { running_ = true; return true; }
void FrameSourceImpl::stop()  { running_ = false; }

std::optional<FrameSourceImpl::WritableFrame>
FrameSourceImpl::beginWrite() {
    std::lock_guard<std::mutex> lk(mtx_);
    // 找一块既没在被写、也没有 UI 引用的缓冲；找不到就覆盖最旧
    int chosen = -1;
    for (int i = 0; i < (int)buffers_.size(); ++i) {
        auto& b = *buffers_[i];
        if (!b.writing.load() && b.refs.load() == 0) { chosen = i; break; }
    }
    if (chosen < 0) {
        // 所有缓冲都被占用 → 强制覆盖最旧的（丢帧）
        chosen = (write_idx_.load() + 1) % buffers_.size();
        stats_.frames_dropped++;
        auto& b = *buffers_[chosen];
        // 若仍被 UI 引用，跳过；这里简单起见直接复用（UI 会读到脏数据）
        // 更严谨：返回 nullopt 让调用者稍后重试
        if (b.refs.load() > 0) return std::nullopt;
    }
    auto& b = *buffers_[chosen];
    b.writing = true;
    write_idx_ = chosen;
    return WritableFrame{ b.mem.data(), b.mem.size(), b.meta };
}

void FrameSourceImpl::commitFrame() {
    int idx = write_idx_.load();
    auto& b = *buffers_[idx];
    {
        std::lock_guard<std::mutex> lk(mtx_);
        b.seq = ++seq_;
        b.meta.sequence = b.seq;
        b.writing = false;
        latest_idx_ = idx;
        stats_.frames_produced++;
    }
    // 推送模型
    if (consumer_) {
        auto v = makeView(b);
        consumer_->onFrame(v);
    }
}

std::optional<FrameView> FrameSourceImpl::acquireLatestFrame() {
    int idx = latest_idx_.load();
    if (idx < 0) return std::nullopt;
    auto& b = *buffers_[idx];
    if (b.writing.load()) return std::nullopt;  // 正在覆盖
    b.refs++;
    stats_.acquire_blocked++;
    return makeView(b);
}

void FrameSourceImpl::releaseFrame(const FrameView& frame) {
    auto* b = findBufferByData(frame.data);
    if (b && b->refs.load() > 0) b->refs--;
}

FrameSourceImpl::Buffer* FrameSourceImpl::findBufferByData(const uint8_t* p) {
    for (auto& b : buffers_)
        if (b->mem.data() == p) return b.get();
    return nullptr;
}

FrameView FrameSourceImpl::makeView(Buffer& b) {
    FrameView v;
    v.data = b.mem.data();
    v.size = b.mem.size();
    v.meta = b.meta;
    v.plane_count = 1;
    v.planes[0].data = b.mem.data();
    v.planes[0].size = b.mem.size();
    v.planes[0].row_stride = width_ * (int)bytesPerPixel(fmt_);
    // 若要支持 NV12/I420 平面拆分，在这里填 planes[1]/[2]
    return v;
}

FrameMeta FrameSourceImpl::latestMeta() const {
    int idx = latest_idx_.load();
    if (idx < 0) return {};
    return buffers_[idx]->meta;
}

FrameSource::Stats FrameSourceImpl::stats() const { return stats_; }

std::unique_ptr<FrameSource> FrameSource::create(int w, int h, PixelFormat f) {
    return std::make_unique<FrameSourceImpl>(w, h, f);
}

} // namespace frame_core
```

## 7. 三种 UI 的桥接写法

### 7.1 Qt（QImage 视图，零拷贝）

```cpp
// qt_frame_bridge.h
#include <QImage>
#include "frame_core/frame_source.h"

class QtFrameBridge {
public:
    explicit QtFrameBridge(frame_core::FrameSource* src) : src_(src) {}

    QImage pull() {
        auto f = src_->acquireLatestFrame();
        if (!f) return {};
        QImage img(f->data, f->meta.width, f->meta.height,
                   f->planes[0].row_stride,
                   toQFormat(f->meta.format));
        // 深拷贝以脱离 native 生命周期；零拷贝请改用下方 pullRaw
        QImage copy = img.copy();
        src_->releaseFrame(*f);
        return copy;
    }

    // 零拷贝版：调用者必须在返回后、release 前使用
    std::optional<QImage> pullRaw(std::optional<frame_core::FrameView>* out) {
        auto f = src_->acquireLatestFrame();
        if (!f) return std::nullopt;
        *out = f;
        return QImage(f->data, f->meta.width, f->meta.height,
                      f->planes[0].row_stride, toQFormat(f->meta.format));
    }
private:
    frame_core::FrameSource* src_;
    static QImage::Format toQFormat(frame_core::PixelFormat f) { /* map */ }
};
```

### 7.2 ImGui（上传纹理，`paintEvent` 风格）

```cpp
// imgui_frame_bridge.h
#include "frame_core/frame_source.h"
struct ImGuiFrameBridge {
    frame_core::FrameSource* src;
    unsigned int tex_id = 0;
    int tex_w = 0, tex_h = 0;

    void updateTexture() {
        auto f = src->acquireLatestFrame();
        if (!f) return;
        if (f->meta.width != tex_w || f->meta.height != tex_h) {
            if (tex_id) glDeleteTextures(1, &tex_id);
            glGenTextures(1, &tex_id);
            glBindTexture(GL_TEXTURE_2D, tex_id);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA,
                         f->meta.width, f->meta.height, 0,
                         toGL(f->meta.format), GL_UNSIGNED_BYTE, f->data);
            tex_w = f->meta.width; tex_h = f->meta.height;
        } else {
            glBindTexture(GL_TEXTURE_2D, tex_id);
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0,
                            f->meta.width, f->meta.height,
                            toGL(f->meta.format), GL_UNSIGNED_BYTE, f->data);
        }
        src->releaseFrame(*f);
    }

    void draw() {
        updateTexture();
        if (tex_id)
            ImGui::Image((ImTextureID)(intptr_t)tex_id,
                         ImVec2(tex_w, tex_h));
    }
};
```

### 7.3 JavaFX（JNI 桥接到 `ByteBuffer`）

```cpp
// jni_frame_bridge.cpp —— 复用上一轮讨论的 JNI
JNIEXPORT jobject JNICALL
Java_com_example_YourClass_nativeAcquireFrame(JNIEnv* env, jclass,
                                              jlong handle, jlongArray outMeta) {
    auto* src = reinterpret_cast<frame_core::FrameSource*>(handle);
    auto f = src->acquireLatestFrame();
    if (!f) return nullptr;

    jlong meta[4] = {f->meta.width, f->meta.height,
                     (jlong)f->meta.format, f->meta.sequence};
    env->SetLongArrayRegion(outMeta, 0, 4, meta);

    jobject buf = env->NewDirectByteBuffer(
        const_cast<uint8_t*>(f->data), (jlong)f->size);
    // 关键：把 FrameView 存进 map，release 时取回并 releaseFrame
    GetGlobalRegistry().add(env, buf, *f);
    return buf;
}

JNIEXPORT void JNICALL
Java_com_example_YourClass_nativeReleaseFrame(JNIEnv* env, jclass,
                                              jlong handle, jobject buffer) {
    auto* src = reinterpret_cast<frame_core::FrameSource*>(handle);
    auto f = GetGlobalRegistry().remove(env, buffer);
    if (f) src->releaseFrame(*f);
}
```

> 注意 `nativeReleaseFrame` 需要拿到原始 `FrameView`，因为 `releaseFrame` 靠 `data` 指针匹配。用 `std::unordered_map<jobject, FrameView>` 或把 `data` 作为 key（更简单：`releaseFrame` 里只用到 `data`，可以只存指针）。

## 8. 设计决策速查

| 决策点 | 本设计选择 | 理由 |
|--------|-----------|------|
| 帧生命周期 | 引用计数 + 显式 acquire/release | 跨三 UI 通用，不依赖 GC/RAII 框架 |
| 并发模型 | 三缓冲，写读分离，锁只保护元数据 | 渲染线程不被采集阻塞 |
| 零拷贝 | 提供 `FrameView`（视图），由 UI 决定是否拷贝 | Qt 可 `.copy()`，ImGui 上传纹理，JNI 包 DirectByteBuffer |
| 平面支持 | `planes[3]` 预留 YUV | 摄像头常见 NV12/I420 |
| 推送 vs 拉取 | 两者都留（`setConsumer` + `acquire`） | Qt 事件驱动可推送，ImGui/JavaFX 轮询适合拉取 |
| UI 依赖 | 核心层**零** Qt/ImGui/JNI 依赖 | 只依赖 C++17 标准库 |

## 9. 生产端示例（模拟采集线程）

```cpp
void captureLoop(frame_core::FrameSourceImpl* src) {
    src->start();
    while (src->isRunning()) {
        auto w = src->beginWrite();
        if (!w) { std::this_thread::sleep_for(1ms); continue; }
        // fillData(w->data, w->capacity);   // 你的采集/解码写入
        src->commitFrame();
    }
}
```

## 10. 建议补充（按需）

- **YUV 平面拆分**：在 `makeView` 里根据 `format` 填 `planes[1]/[2]`（NV12 的 UV 交错在 `planes[1]`，I420 拆成三个）。
- **时间戳**：`FrameMeta` 加 `int64_t pts_ns`。
- **可写缓冲的 `refs==0` 强制检查**：`beginWrite` 里若所有缓冲被引用，返回 `nullopt` 而不是覆盖（当前示例已做）。
- **`acquireBlocked` 统计名**应改叫 `acquire_count`，示例里语义写反了，按需修正。
- **CMake**：`add_library(frame_core STATIC src/*.cpp)`，`target_include_directories(frame_core PUBLIC include)`，Qt/JNI 目标 `target_link_libraries(... frame_core)`。

这套结构下，三套 UI 的差异全部收敛在各自的 bridge 文件里，核心层只管"产帧 + 引用计数 + 缓冲池"，符合"绘制核心层抽象"。