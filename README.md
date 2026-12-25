# SoftApHelper (Xposed)

SoftAp static server IP(v4) for Android 9+

SoftAp unmetered flags for Android 10+

SoftAp 5 GHz ACS channel preferences for Android 13+

## 功能
1. 固定IP地址 (Android 9+)
2. 隐藏热点计费标记 (Android 10+)
3. 优先使用指定的 5 GHz 自动选信道候选 (Android 13+)

## 安卓16适配
固定 IP 使用安卓 16 的 RoutingCoordinator 分配流程。此前在**一加 Ace 5（PKG110）**上用 LSPosed 2.2.1（7912，API 102）验证过 Wi-Fi 热点和 USB 网络共享可用。计费标记和 5 GHz 候选信道是否生效，需要分别查看日志并实测。

## 安卓14已知问题：
部分安卓14系统由于存在缓存，需要手动**重新优化Tethering**，模块才能生效

LSPosed-模块-SoftApHelper-长按Tethering-重新优化-重启手机

[图片示例](https://xhy-1252675344.cos.ap-beijing.myqcloud.com/imgs/softap-redex.jpg)

## 注意
**网络前缀冲突**会导致网络连接失败（`Android 10`及以下），或退回系统分配的地址（`Android 11`及以上，日志提示前缀冲突）。

wifi热点为`192.168.43.1`，同时提供了`192.168.1.1`版本（`43.1`**连不上的先试试这个**）。

支持设置`WIFI`、`USB`、`蓝牙`的热点IP（`Android 11`及以上）。


| Type      | IP                             |
|-----------|--------------------------------|
| USB       | 192.168.42.1                   |
| WIFI      | WIFI_HOST_IFACE_ADDR(43.1/1.1) |
| BlueTooth | 192.168.44.1                   |
| P2P       | 192.168.49.1                   |
| ETHERNET  | 192.168.45.1                   |

## 下载
[Release](https://github.com/XhyEax/SoftApHelper/releases)

## 作用域
推荐使用`LSPosed`指定作用域（已配置推荐作用域）
### 安卓11及以下
系统框架

### 安卓12及以上（以及部分安卓11设备）
先勾选 **系统框架**：新版 RoutingCoordinator 路径的固定 IP、Wi-Fi 的 hostapd 计费标记和 5 GHz 候选信道都在此处理。

当 Tethering 在独立进程运行时，还需勾选实际运行的 Tethering 包，以覆盖 **DHCP 计费标记**和仍走旧版 IpServer 路径的**固定 IP**。如果 LSPosed 无法勾选该包，请分别检查这两项是否生效；系统框架侧生效不能证明独立进程侧也生效。常见包名：

- `com.google.android.networkstack.tethering.inprocess`
- `com.android.networkstack.tethering.inprocess`
- `com.google.android.networkstack.tethering`
- `com.android.networkstack.tethering`

修改作用域后重启设备。

## 连接测试&问题反馈
开启热点后，查看客户端实际获得的网关：默认 Wi-Fi 为 `192.168.43.1`（另一版本为 `192.168.1.1`），USB 为 `192.168.42.1`。也可进入手机的 `adb shell`，用 `ifconfig` 查看共享接口地址。

在 LSPosed 日志中，`Hook installed` 表示注册，`Hook applied: DHCP` 和 `Hook applied: hostapd` 分别表示对应进程执行了计费标记 Hook。5 GHz 日志记录候选列表或跳过原因；实际信道和频宽以客户端或手机的 Wi-Fi 诊断信息为准。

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

### 安卓15
旧版Tethering的Hook点同安卓14，新版Tethering的Hook点同安卓16。

### 安卓16
`android.net.connectivity.com.android.net.module.util.PrivateAddressCoordinator`的`requestStickyDownstreamAddress`函数。

[PrivateAddressCoordinator.java](https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/tags/android-16.0.0_r1/staticlibs/device/com/android/net/module/util/PrivateAddressCoordinator.java)
```java
public LinkAddress requestStickyDownstreamAddress(int interfaceType, int scope,
        IIpv4PrefixRequest request)
```

设置固定地址为缓存候选，保留系统原有的地址登记、冲突检测和释放流程。

## 隐藏热点计费标记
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

安卓 16 同时 Hook `HostapdHalAidlImp.prepareNetworkParams`，将 hostapd 的计费标记设为 `false`。这两处是独立信号，客户端仍可能有自己的流量计费设置。

## 5 GHz 热点信道
### 方法1：使用本插件
安卓 13 及以上：启动热点时，如果 5 GHz 仍是自动选信道、没有配置 ACS 候选，且设备支持 ACS offload，模块会在 `149,153,157,161,165` 中选出当前设备、地区、厂商和共存条件允许的候选。也适用于包含 5 GHz 的混合频段配置；不会强制选 5 GHz。没有可用候选时沿用系统选择。频宽沿用原有的自动值或显式上限。

### 方法2：使用VPNHotspot
使用[VPNHotspot](https://github.com/Mygod/VPNHotspot)设置系统热点配置。

安卓12及以下：指定AP频段为特定信道。

安卓13+：指定频段为5G，ACS可选频段为信道，或指定AP频段为特定信道。

手机重启后可能需要手动指定。


## 感谢
[@mmfmkuang](https://github.com/mmfmkuang)

[@dsfgdadg](https://github.com/dsfgdadg)
