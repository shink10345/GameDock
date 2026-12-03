# GameDock 系统增强（LSPosed 模块）

为 GameDock 提供**应用层做不到**的系统增强。作用域：`com.dsh.gamedock`。

## 当前实现

| Hook | 作用 |
|---|---|
| `Activity.onResume` 日志 | 观察记录窗口，便于排查「记录中断」 |

> 早期版本会强制 `Prefs.rootEnhance()` 返回 true，绕过了隐藏功能的开启门槛；该 Hook 已移除。
> 模块现在只保留诊断用途，作为后续系统级 Hook 的接入点。

## 构建

```sh
bash build.sh     # 产出 dist/GameDockHook.apk
```

- 用 `stub/` 里的 Xposed API 占位类编译，`d8` 只打包 `com/dsh/gamedock/hook/**`；
- 运行时 `de.robv.android.xposed.*` 由 LSPosed 框架提供；
- 与主工程共用 keystore（`gamedock.keystore`）与构建工具链。

> 已知：本机环境 d8 不产出 dex（版本/路径问题），需在正常工具链环境重跑；
> 源码与清单已就绪，`xposed_init` 指向 `com.dsh.gamedock.hook.Entry`。

## 能继续做什么（需要真机迭代）

1. **真正的双向返回动画**：Hook `com.android.server.wm` 的返回动画，拿到上一页快照；
2. **服务存活**：Hook `ActivityManagerService`/`ProcessList` 降低 GameDock 被杀优先级；
3. **电池优化白名单**：Hook `DeviceIdleController` 自动加入豁免名单。
