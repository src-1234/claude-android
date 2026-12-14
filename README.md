# Claude for Android（第三方非官方客户端）

Claude 风格的安卓对话客户端：原生外壳 + 本地 HTML 界面，直连 DeepSeek 官方接口，安装即用，**仅支持 Android**。

![home](https://raw.githubusercontent.com/src-1234/claude-android/main/docs/home.png)

## 特性

- 主界面 1:1 还原：`✳ Evening thoughts` 标题 + 圆角输入卡（+ / Chat / Cowork / 麦克风 / 声波）
- **单模型，无模型设置**：界面里没有任何模型或档位选择入口，模型在代码中固定
- **Chat**：流式回复、多轮上下文、Markdown 与代码块渲染
- **Cowork**：独立工作界面，把任务整件交出去 —— 任务卡显示 `Running → DONE`，并走完 Understand → Work → Deliver 三步
- **图片解读**：输入框左侧 `+` 选图，本地压缩后以多模态消息发送，可直接问「这张图里有什么」
- 应用内不出现任何 Key 配置入口，通道内置
- 原生 HttpURLConnection 直连流式接口，避免 WebView 跨域问题
- 出错有明确提示：余额不足 / Key 失效 / 请求过频 分别给不同文案

![cowork](https://raw.githubusercontent.com/src-1234/claude-android/main/docs/cowork.png)

## 安装

1. 打开 [Releases](https://github.com/src-1234/claude-android/releases) 下载最新的 `Claude-v1.3.apk`
2. 手机设置允许「安装已知来源应用」
3. 安装后直接打开即可对话（Android 6.0 及以上）

v1.3 与 v1.1 / v1.2 签名一致，可直接覆盖升级。

## 从源码构建

不需要 Gradle，`build.sh` 直接用 aapt2 + javac + d8 + apksigner 打包：

```bash
# 需要：JDK 17、Android build-tools 34、platform android-34
export ANDROID_SDK=/path/to/android-sdk
./build.sh          # 产出 Claude-v1.3.apk
```

目录结构：

```
app/src/main/
  AndroidManifest.xml
  java/com/claudeintl/app/MainActivity.java   # WebView 外壳 + 流式 HTTP 桥 + 选图
  assets/index.html                           # 全部界面与对话逻辑
  assets/star.png, assets/fonts/              # 图标与衬线字体
  res/                                        # 图标、主题、字符串
```

## 说明

- 本项目是个人使用的第三方客户端，与 Anthropic / DeepSeek 官方无关，界面商标归其所有者。
- 上游为 DeepSeek 官方接口，账户余额为 0 时所有请求返回 402，应用会直接提示「account balance is 0」。
- 若上游限频，会提示「Too many requests」，稍等即可继续。