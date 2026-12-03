# 系统进程桥（LSPosed 模块 · v1.0.1）

给 **游戏坞（`com.dsh.gamedock`）** 提供系统级运行进程列表的 LSPosed 模块。
作用域只有一个：**系统框架（`android` / system_server）**。游戏坞侧不需要加载模块，
也不需要 root —— 它调用的是公开的 `ActivityManager` 接口。

## 为什么需要模块

普通应用调用 `ActivityManager.getRunningAppProcesses()` 只能看到自己（Android 10+ 的
过滤），`getProcessMemoryInfo()` 对其它 pid 也返回 0；而且应用进程受
`hidepid=invisible` 限制，读不到别的 `/proc/<pid>`。这些限制在 system_server 里
才会消失，所以必须把代码注入系统框架。

## 实现方式

| Hook | 做什么 |
|---|---|
| `ActivityManagerService#getRunningAppProcesses()` | 调用方是游戏坞时，先 `Binder.clearCallingIdentity()` 把本次调用临时换成系统身份，AMS 的 `isGetTasksAllowed()` 返回 true，于是返回全部用户进程（含 system_server、systemui、所有应用），after 钩子立即还原身份。 |
| `ActivityManagerService#getProcessMemoryInfo(int[])` | 同样的临时提权，让游戏坞能读到所有 pid 的 PSS（否则非本进程都是 0）。 |
| `/proc` 补全 | AMS 只管理应用进程；system_server 属于 `readproc` 组（gid 3009），可以读全量 `/proc`，因此再补上 `surfaceflinger`、`logd`、`zygote` 这类原生系统进程。读不到时安静跳过，不影响 AMS 部分。 |

两个钩子都只对 **uid 等于 `com.dsh.gamedock`** 的调用方生效，其它应用看到的仍是系统
原本的过滤结果。

`getRunningAppProcesses`（AMS 列表 + `/proc` 补全 + 标记项）和 `getProcessMemoryInfo`
（按 pid 批次）的结果都会缓存 **3 秒**：连续刷新或轮询时直接返回缓存，不会每次都占用
system_server 的 binder 线程去扫 `/proc` / 计算 PSS。

### 给游戏坞的协议

- 列表里会额外放一个标记项（**追加在末尾，不是第一个；客户端遍历查找，不依赖顺序**）：
  `processName = "dsh:sysproc"`、`pid = 0`、`uid = 0`，`lru` 字段是协议版本（当前 `1`）。
- 列表项就是标准 `ActivityManager.RunningAppProcessInfo`：`pid / uid / processName /
  pkgList / importance / lru` 都有；原生进程的 `pkgList` 为空、`importance` 为
  `IMPORTANCE_CACHED`。
- 协议不匹配时游戏坞会显示「模块协议不匹配，请升级模块」。

## 构建

```sh
bash build.sh          # 产出 dist/SysProcHook.apk
```

- 用 `stub/` 的 Xposed API 占位类编译，`d8` 只打包 `com/dsh/sysproc/hook/**`；
- 与主工程共用 keystore（`../../gamedock.keystore`）和工具链；
- 版本号在 `AndroidManifest.xml` 里（`versionCode/versionName`）。

## 安装与启用

1. `pm install -r dist/SysProcHook.apk`（或用文件管理器安装）；
2. LSPosed → 模块 →「系统进程桥」→ 打开「启用模块」；
3. 作用域确认勾选 **「系统框架」**（清单里通过 `xposedscope` 声明了推荐作用域）；
4. **重启手机**（system_server 只在启动时注入，作用域改动必须重启生效）。

> 模块使用经典 Xposed API，LSPosed 里会显示 `legacy` 徽标，属正常。

## 验证

- LSPosed 日志里应有：
  ```
  [SysProcBridge] attached to system_server
  [SysProcBridge] target uid=xxxxx
  [SysProcBridge] hooks installed: 2/2
  ```
- 游戏坞 → 设置 → 数据 → **系统进程**：来源应显示「LSPosed · 系统框架」，
  列表能看到 `system_server`、`com.android.systemui` 等；点按行能看 pid/uid/内存/状态。
- 模块没生效时，若游戏坞开了「root 增强」，会自动回退到 `su -c ps` 备用通道，
  来源显示「root 备用通道」。

## 已知边界

- 只对游戏坞生效，不是通用的进程查询服务；
- AMS 列表不含内核线程（没有 cmdline 的会跳过），原生进程靠 `/proc` 补；
- 内存：AMS 通道用 `getProcessMemoryInfo`（PSS），`/proc` 补的原生进程可能拿不到 PSS；
- 系统作用域改动后必须重启，这是 LSPosed 的注入机制决定的。
