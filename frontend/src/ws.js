/**
 * Reconnecting lounge socket. The server authenticates the handshake with the
 * access token in the query string, then streams state, chat, queue, and
 * Soundclash events. Ping/pong doubles as the live latency probe.
 */
export class LoungeSocket {
  constructor({ loungeId, token, onEvent, onStatus, onLatency }) {
    this.loungeId = loungeId;
    this.token = token;
    this.onEvent = onEvent;
    this.onStatus = onStatus;
    this.onLatency = onLatency;
    this.ws = null;
    this.closed = false;
    this.retry = 0;
    this.pingTimer = null;
    this.reconnectTimer = null;
  }

  connect() {
    if (this.closed) return;
    this.onStatus?.('connecting');
    const proto = location.protocol === 'https:' ? 'wss' : 'ws';
    const url = `${proto}://${location.host}/ws/lounges/${encodeURIComponent(this.loungeId)}?token=${encodeURIComponent(
      this.token || ''
    )}`;
    const ws = new WebSocket(url);
    this.ws = ws;

    ws.onopen = () => {
      this.retry = 0;
      this.onStatus?.('connected');
      this.startPing();
    };

    ws.onmessage = (event) => {
      let frame;
      try {
        frame = JSON.parse(event.data);
      } catch {
        return;
      }
      if (frame.event === 'pong') {
        const sent = frame.data?.clientTs;
        if (sent) {
          const latency = Math.max(0, Date.now() - sent);
          this.onLatency?.(latency);
          this.send('latency.report', { latencyMs: latency });
        }
        return;
      }
      this.onEvent?.(frame.event, frame.data);
    };

    ws.onerror = () => this.onStatus?.('error');

    ws.onclose = () => {
      this.stopPing();
      if (this.closed) {
        this.onStatus?.('closed');
        return;
      }
      this.onStatus?.('reconnecting');
      const delay = Math.min(15000, 800 * Math.pow(1.7, this.retry++));
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = setTimeout(() => this.connect(), delay);
    };
  }

  send(type, payload = {}) {
    if (this.ws?.readyState === WebSocket.OPEN) {
      this.ws.send(JSON.stringify({ type, payload }));
      return true;
    }
    return false;
  }

  startPing() {
    this.stopPing();
    const ping = () => this.send('ping', { clientTs: Date.now() });
    ping();
    this.pingTimer = setInterval(ping, 15000);
  }

  stopPing() {
    if (this.pingTimer) {
      clearInterval(this.pingTimer);
      this.pingTimer = null;
    }
  }

  close() {
    this.closed = true;
    this.stopPing();
    clearTimeout(this.reconnectTimer);
    try {
      this.ws?.close();
    } catch {
      // ignore
    }
  }
}
