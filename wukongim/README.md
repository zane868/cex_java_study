# WuKongIM 部署说明

本文记录 `biz.zood.work` 上 WuKongIM 单节点部署方式，用于后续 CEX 行情、订单、资产变更实时推送。

官方文档：

- https://docs.githubim.com/zh/installation/linux/single-node

## 服务器信息

```text
Host: biz.zood.work
SSH: ssh root@biz.zood.work
Public IP: 124.221.165.161
Private IP: 10.0.0.17
OS: Ubuntu Linux
Arch: x86_64
WuKongIM version: 2.2.0-20250426
```

## 安装目录

```text
/opt/wukongim
├── wukongim
├── wk.yaml
└── wukongim_data/
```

## 配置文件

服务器上的配置文件路径：

```bash
/opt/wukongim/wk.yaml
```

当前配置：

```yaml
mode: "release"
rootDir: "./wukongim_data"
cluster:
  nodeId: 1001
  serverAddr: "10.0.0.17:11110"
external:
  ip: "124.221.165.161"
```

## Systemd 服务

服务文件：

```bash
/etc/systemd/system/wukongim.service
```

当前关键配置：

```ini
[Service]
Environment=HOME=/root
Environment=USER=root
WorkingDirectory=/opt/wukongim
ExecStart=/opt/wukongim/wukongim --config /opt/wukongim/wk.yaml
ExecStop=/opt/wukongim/wukongim stop
Restart=always
RestartSec=3
LimitNOFILE=1048576
```

注意：当前 WuKongIM 二进制启动时依赖 `$HOME`，所以 systemd 里显式设置了 `HOME=/root`。

常用命令：

```bash
systemctl status wukongim
systemctl restart wukongim
systemctl stop wukongim
systemctl enable wukongim
journalctl -u wukongim -f
```

## 端口

| 端口 | 用途 | 访问范围 |
| --- | --- | --- |
| 5100 | TCP 客户端连接 | 公网 |
| 5200 | WebSocket 客户端连接 | 公网 |
| 5300 | 管理后台 | 公网，建议后续收敛 |
| 5172 | Demo 页面 | 公网，建议后续关闭或收敛 |
| 5001 | 内部 HTTP API | 仅内网 `10.0.0.0/8` |
| 11110 | 集群通信 | 仅内网 `10.0.0.0/8` |

公网访问：

```text
Manager: http://biz.zood.work:5300/web/
Demo:    http://biz.zood.work:5172/chatdemo/
WS:      ws://biz.zood.work:5200
TCP:     biz.zood.work:5100
```

## 防火墙规则

已通过 `ufw` 开放：

```bash
ufw allow 5100/tcp comment 'WuKongIM tcp client'
ufw allow 5200/tcp comment 'WuKongIM websocket'
ufw allow 5300/tcp comment 'WuKongIM monitor'
ufw allow 5172/tcp comment 'WuKongIM demo'
ufw allow from 10.0.0.0/8 to any port 5001 proto tcp comment 'WuKongIM internal http api'
ufw allow from 10.0.0.0/8 to any port 11110 proto tcp comment 'WuKongIM internal cluster'
```

查看规则：

```bash
ufw status numbered
```

## 部署步骤复盘

服务器直连 GitHub 下载较慢，所以采用本机下载后上传：

```bash
curl -L -o /private/tmp/wukongim-linux-amd64 \
  https://github.com/WuKongIM/WuKongIM/releases/download/latest/wukongim-linux-amd64

scp /private/tmp/wukongim-linux-amd64 root@biz.zood.work:/opt/wukongim/wukongim.new
```

服务器安装：

```bash
ssh root@biz.zood.work
cd /opt/wukongim
chmod +x wukongim.new
mv wukongim.new wukongim
systemctl daemon-reload
systemctl enable wukongim
systemctl restart wukongim
```

## 验证

本地验证：

```bash
curl -L -s -o /dev/null -w 'manager=%{http_code}\n' http://biz.zood.work:5300/web/
curl -L -s -o /dev/null -w 'demo=%{http_code}\n' http://biz.zood.work:5172/chatdemo/
```

期望结果：

```text
manager=200
demo=200
```

服务器验证：

```bash
ssh root@biz.zood.work 'systemctl is-active wukongim; systemctl is-enabled wukongim; ss -lntp | grep wukongim'
```

期望看到：

```text
active
enabled
0.0.0.0:5100
0.0.0.0:5200
*:5300
*:5172
*:5001
0.0.0.0:11110
```

## CEX 行情推送规划

推荐链路：

```text
撮合服务
  -> Kafka: order/trade/depth events
  -> market-push-service
      - 聚合 ticker
      - 合并 depth 增量
      - 生成 kline
      - 批量 latest trades
      -> WuKongIM channels
          -> Umi 前端订阅
```

建议频道：

```text
market.ETH-USDT.ticker
market.ETH-USDT.depth.20
market.ETH-USDT.trades
market.ETH-USDT.kline.1m
user.{userId}.orders
user.{userId}.assets
user.{userId}.wallet
```

推送频率建议：

```text
ticker: 1s
depth: 100ms - 250ms 合并推送
trades: 100ms 批量推送
kline: 1s 更新当前 candle
用户订单/资产/钱包: 状态变更即时推送
```

## 后续安全建议

- 给 `5300` 管理后台加 Nginx HTTPS 和访问白名单。
- Demo 端口 `5172` 只在调试期开放，生产建议关闭。
- `5200` WebSocket 建议通过 HTTPS 域名反代成 `wss://`。
- 对用户私有频道使用服务端签发 token，避免前端任意订阅。
- 行情推送只做实时体验，撮合事件和资产账本仍以 Kafka/PostgreSQL 为准。
