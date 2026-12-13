# Claude for Android（第三方非官方客户端）

Claude 风格的安卓对话客户端：原生外壳 + 本地 HTML 界面，直连 AI 服务，安装即用，**仅支持 Android**。

![home](https://raw.githubusercontent.com/src-1234/claude-android/main/docs/home.png)

## 特性

- 主界面 1:1 还原：`✳ Evening thoughts` 标题 + 圆角输入卡（+ / Chat / Cowork / Opus 5.5 Medium / 麦克风 / 声波）
- 右下角 `Opus 5.5 · Medium` 可切换 8 个 Claude 模型（Opus 5.5 / Opus 5 / Opus 4.8 / Opus 4.7 / Sonnet 5.5 / Sonnet 5 / Haiku 5.5 / Haiku 4.5）与 Low / Medium / High 档位
- 流式回复、多轮上下文、代码块与 Markdown 渲染
- 应用内不出现任何 Key 配置入口，通道内置
- 原生 HttpURLConnection 直连流式接口，避免 WebView 跨域问题

## 安装

1. 打开 [Releases](https://github.com/src-1234/claude-android/releases) 下载最新的 `Claude-v1.2.apk`
2. 手机设置允许「安装已知来源应用」
3. 安装后直接打开即可对话（Android 6.0 及以上）

## 从源码构建

不需要 Gradle，`build.sh` 直接用 aapt2 + javac + d8 + apksigner 打包：

```bash
# 需要：JDK 17、Android build-tools 34、platform android-34
export ANDROID_SDK=/path/to/android-sdk
./build.sh          # 产出 Claude-v1.2.apk
```

目录结构：

```
app/src/main/
  AndroidManifest.xml
  java/com/claudeintl/app/MainActivity.java   # WebView 外壳 + 流式 HTTP 桥
  assets/index.html                           # 全部界面与对话逻辑
  assets/star.png, assets/fonts/              # 图标与衬线字体
  res/                                        # 图标、主题、字符串
```

## 说明

- 本项目是个人使用的第三方客户端，与 Anthropic 官方无关，界面商标归其所有者。
- 上游接口对请求频率有限制（当前通道约 3 次/分钟），触发时会提示「Too many requests」，稍等即可继续。