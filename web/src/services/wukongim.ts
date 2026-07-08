import { API_BASE } from './market';

export type WukongImConfig = {
  websocketUrl: string;
  depthChannel: string;
};

export async function fetchWukongImConfig(): Promise<WukongImConfig> {
  const response = await fetch(`${API_BASE}/api/market/push-config`);
  if (!response.ok) {
    throw new Error(`wukongim config request failed: ${response.status}`);
  }
  return response.json();
}

export function connectWukongIm(config: WukongImConfig, onStatus: (status: string) => void) {
  const socket = new WebSocket(config.websocketUrl);
  let handshakeOpened = false;
  socket.onopen = () => {
    handshakeOpened = true;
    onStatus(`WuKongIM 握手成功 · ${config.depthChannel}`);
  };
  socket.onerror = () => onStatus(`WuKongIM 连接异常 · ${config.websocketUrl}`);
  socket.onclose = () => {
    onStatus(
      handshakeOpened
        ? `WuKongIM 服务在线 · 待 SDK 登录订阅 ${config.depthChannel}`
        : `WuKongIM 无法连接 · ${config.websocketUrl}`,
    );
  };
  return socket;
}
