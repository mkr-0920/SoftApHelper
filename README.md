# SoftApHelper (Xposed)

SoftAp static server IP(v4) for Android 9+

SoftAp type hide for Android 10+

SoftAp 5G channel and bandwidth lock for Android 13+ 

**v1.101 已适配 Android 16，并在一加 Ace 5（PKG110）上完成实机测试，Wi-Fi 热点与 USB 网络共享正常。**

## 功能
1. 固定IP地址 (Android 9+)
2. 隐藏热点类型 (Android 10+)
3. 锁定5G信道和频宽 (Android 13+)

## Android 16 适配与验证

已完成 Android 16 适配，并在一加 Ace 5 上验证 Wi-Fi 热点与 USB 网络共享正常。适配实现对照 AOSP `android-16.0.0_r1`，主要改动如下：

- 使用新版 Connectivity `PrivateAddressCoordinator.requestStickyDownstreamAddress` 的地址缓存候选机制，保留系统原有地址登记、冲突通知和释放流程。固定网段与上游、其他接口或保留网段冲突时使用系统分配结果。
- USB NCM 使用 `192.168.42.1/24`。同时开启 USB 与 NCM 等共享方式时，相同网段不会被重复预留。
- 监听相关系统类的延迟加载，支持 Connectivity 服务的 jarjar 包名。Android 15/16 新路径必须勾选 **系统框架**，只勾选 Tethering 不足以注入 Connectivity 服务。
- 仅 Hook 已识别的 Android 13–16 `SoftApConfiguration` 构造签名；未知布局保留系统配置并输出日志。
- 分别处理 DHCP 的 `setMetered` 和 Wi-Fi hostapd 的计费参数。这不保证所有客户端都无法识别手机热点。
- 应用界面仅说明支持条件，不检测 Hook 是否生效。5 GHz 设置是 ACS 信道偏好和最大带宽上限，实际值取决于硬件、地区和上游 Wi-Fi 信道复用。

安装后启用模块、勾选系统框架并重启。检查 LSPosed 日志中的 `Hook installed`、`Preferred address`、`Conflicting prefix` 或 `Unsupported` 信息。测试热点连续开关、客户端获取 DHCP 地址及 DNS/外网访问、切换上游、与固定网段相同的上游网络，以及多个共享接口同时开启。以太网共享也需单独验证。

构建使用 Android SDK 36，应用 `targetSdk` 暂保持 33；系统进程 Hook 的适配由运行时签名和字段检测决定。JVM 回归测试覆盖冲突回退、请求登记/释放模型、Binder 请求身份和签名校验，不能替代安卓设备上的 Xposed 注入测试。

对照源码：[PrivateAddressCoordinator](https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/tags/android-16.0.0_r1/staticlibs/device/com/android/net/module/util/PrivateAddressCoordinator.java)、[RoutingCoordinatorService](https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/tags/android-16.0.0_r1/staticlibs/device/com/android/net/module/util/RoutingCoordinatorService.java)、[HostapdHalAidlImp](https://android.googlesource.com/platform/packages/modules/Wifi/+/refs/tags/android-16.0.0_r1/service/java/com/android/server/wifi/HostapdHalAidlImp.java)。

### 实机验证：Android 16 / LSPosed API 102

测试日期：2026-10-10。设备：**一加 Ace 5（OnePlus Ace 5，PKG110）**；系统：Android 16（API 36）；框架：LSPosed 2.2.1（7912，API 102）。测试使用 `1.101-dev`，验证后的适配代码已随 **v1.101** 提交。

- 修复了系统 APEX 子类加载器在 zygote 中预加载导致 Hook 遗漏的问题：读取 `SystemServerClassLoaderFactory.sLoadedPaths`，并监听后续加载器获取。仅监听 `ClassLoader.loadClass` 不足以发现这些类。
- 支持设备 Wi-Fi 模块实际使用的 `com.android.wifi.x.android.hardware.wifi.hostapd.NetworkParams` 包名。
- 软重启后，USB `rndis0` 固定为 `192.168.42.1/24`，电脑通过 DHCP 获取同网段地址；指定 USB 客户端源地址访问网关、外网 IP 和通过网关查询 DNS 均成功。
- 同时开启系统 Wi-Fi 热点，`wlan2` 固定为 `192.168.43.1/24`，实际运行在 153 信道（5765 MHz）、80 MHz 带宽；hostapd 配置为 `interworking=0`。
- Wi-Fi 客户端获得 `192.168.43.120`；指定该源地址访问网关和外网 IP 成功，指定真实目标 IP 并保留域名及 TLS SNI 的 HTTPS 请求返回 200。用户自行测试 Wi-Fi 热点，确认正常。
- 测试电脑运行 Mihomo，DNS 查询出现 `198.18.0.0/15` 范围的 Fake-IP，因此 HTTPS 验证使用真实目标 IP，避免把代理路径与模块行为混为一谈；未修改电脑的代理设置。
- 以上设备结果不等于所有 ROM 已验证；客户端是否仍识别为热点、以太网共享及发生网段冲突时的实际行为需要另行核验。

## 安卓14已知问题：
部分安卓14系统由于存在缓存，需要手动**重新优化Tethering**，模块才能生效

LSPosed-模块-SoftApHelper-长按Tethering-重新优化-重启手机

[图片示例](https://xhy-1252675344.cos.ap-beijing.myqcloud.com/imgs/softap-redex.jpg)

## 注意
**网络前缀冲突**会导致网络连接失败（`Android 10`及以下）或仍使用随机IP（`Android 11`及以上，日志提示`isConflictPrefix`）。

wifi热点为`192.168.43.1`，同时提供了`192.168.1.1`版本（`43.1`**连不上的先试试这个**）。

支持设置`WIFI`、`USB`、`蓝牙`的热点IP（`Android 11`及以上）。


| Type      | IP                             |
|-----------|--------------------------------|
| USB       | 192.168.42.1                   |
| WIFI      | WIFI_HOST_IFACE_ADDR(43.1/1.1) |
| BlueTooth | 192.168.44.1                   |
| P2P       | 192.168.49.1                   |
| ETHERNET  | 192.168.45.1                   |

安卓13+开启5G热点时，如果未指定5G信道(未指定单个channel或者使用allowedAcsChannels)，模块将锁定频段为`149,153,157,161,165`，最大频宽为`320MHZ`(受硬件限制，实际可能只有`80MHZ`)。

如果需要锁定频段为其他范围（比如`36,40,44`），请使用[VPNHotspot](https://github.com/Mygod/VPNHotspot)，填写`5 GHz ACS 可选频段`。

## 下载
[Release](https://github.com/XhyEax/SoftApHelper/releases)

## 作用域
推荐使用`LSPosed`指定作用域（已配置推荐作用域）
### 安卓11及以下
系统框架

### 安卓12及以上（以及部分安卓11设备）
注意：高版本LSPosed勾选Tethering失败是正常现象，不影响插件生效

系统框架（一般只钩这个就可以了，勾选Tethering是保险起见）

`com.google.android.networkstack.tethering.inprocess`

`com.android.networkstack.tethering.inprocess`

`com.google.android.networkstack.tethering`

`com.android.networkstack.tethering`

## 连接测试&问题反馈
开启热点后，手机端使用`ifconfig`命令查看IP（或usb连接电脑后，进入`adb shell`执行）。或使用其他机器连接热点后，`ping 192.168.43.1`。

如果插件未生效，作用域可尝试勾选更多包名包含`networkstack.tethering`的应用。

若仍未生效，请上传设备执行`ifconfig`的结果，以及`/apex/com.android.tethering/priv-app/`下的apk到[Issues](https://github.com/XhyEax/SoftApHelper/issues)。

## 关于热点IP自定义
由于涉及配置保存，需要适配不同的安卓系统版本(系统层面限制)以及Xposed版本(API)，时间成本较高，该功能暂不考虑开发。

解决方法：自行使用MT管理器重编译dex，把192.168.43.1替换成目标IP

## 原理
[安卓9 固定Wifi热点IP (Xposed)](https://blog.xhyeax.com/2021/03/01/android-9-set-hotpot-ip/)

[安卓10、11 固定Wifi热点IP (Xposed)](https://blog.xhyeax.com/2021/12/06/android-10-11-hostpot-set-ip/)

[安卓12 固定Wifi热点IP (Xposed)](https://blog.xhyeax.com/2022/07/06/android-12-hostpot-set-ip/)

## 固定热点IP-Hook点
### 安卓9
`com.android.server.connectivity.tethering.TetherInterfaceStateMachine`的`getRandomWifiIPv4Address`函数。

[TetherInterfaceStateMachine.java#259](http://aospxref.com/android-9.0.0_r61/xref/frameworks/base/services/core/java/com/android/server/connectivity/tethering/TetherInterfaceStateMachine.java#259)
```java
private String getRandomWifiIPv4Address()
```

### 安卓10
`android.net.ip.IpServer`的`getRandomWifiIPv4Address`函数。

[IpServer.java#469](http://aospxref.com/android-10.0.0_r47/xref/frameworks/base/services/net/java/android/net/ip/IpServer.java#469)
```java
private String getRandomWifiIPv4Address()
```

### 安卓11
`android.net.ip.IpServer`的`requestIpv4Address`函数。

[IpServer.java#645](http://aospxref.com/android-11.0.0_r21/xref/frameworks/base/packages/Tethering/src/android/net/ip/IpServer.java#645)
```java
private LinkAddress requestIpv4Address()
```

由于该函数还被用于其他方式的网络共享及更换前缀，所以需要判断网络类型（`mInterfaceType == TETHERING_WIFI`）和调用者（遍历堆栈查找`configureIPv4`），最后进行替换。


### 安卓12
`android.net.ip.IpServer`的`requestIpv4Address`函数。

[IpServer.java#655](http://aospxref.com/android-12.0.0_r3/xref/packages/modules/Connectivity/Tethering/src/android/net/ip/IpServer.java#655)
```java
private LinkAddress requestIpv4Address(final boolean useLastAddress)
```

### 安卓13
Hook点同安卓12

[IpServer.java#664](http://aospxref.com/android-13.0.0_r3/xref/packages/modules/Connectivity/Tethering/src/android/net/ip/IpServer.java#664)
```java
private LinkAddress requestIpv4Address(final boolean useLastAddress)
```

### 安卓14
Hook点同安卓12（参数有变化，但函数名没变）

[IpServer.java#684](http://aospxref.com/android-14.0.0_r2/xref/packages/modules/Connectivity/Tethering/src/android/net/ip/IpServer.java#684)
```java
private LinkAddress requestIpv4Address(final int scope, final boolean useLastAddress)
```

## 隐藏热点类型
`android.net.dhcp.DhcpServingParamsParcelExt`的`setMetered`函数。

```java
    /**
     * Set whether the DHCP server should send the ANDROID_METERED vendor-specific option.
     *
     * <p>If not set, the default value is false.
     */
    public DhcpServingParamsParcelExt setMetered(boolean metered) {
        this.metered = metered;
        return this;
    }
```

### 安卓15
Hook点同安卓14

## 固定5G热点信道
### 方法1：使用本插件
（TODO）安卓12及以下：指定AP频段为特定信道。

安卓13+：如果开启5G热点时，未指定5G信道(单个channel或者allowedAcsChannels)，锁定频段为`149,153,157,161,165`，频宽为`320MHZ`(受硬件限制，实际可能只有`80MHZ`)。

### 方法2：使用VPNHotspot
使用[VPNHotspot](https://github.com/Mygod/VPNHotspot)设置系统热点配置。

安卓12及以下：指定AP频段为特定信道。

安卓13+：指定频段为5G，ACS可选频段为信道，或指定AP频段为特定信道。

手机重启后可能需要手动指定。


## 感谢
[@mmfmkuang](https://github.com/mmfmkuang)

[@dsfgdadg](https://github.com/dsfgdadg)
