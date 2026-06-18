const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || "").trim().replace(/\/$/, "");
const DASHBOARD_WS_URL = (
  import.meta.env.VITE_DASHBOARD_WS_URL ||
  import.meta.env.VITE_WS_BASE_URL ||
  ""
).trim();

const EVENT_NAMES = [
  "auth-event-updated",
  "seat-powered-on",
  "seat-powered-off",
  "seat-session-started",
  "seat-session-finished",
  "seat-status-updated",
  "seat-updated",
  "esp32cam-seat-opened",
  "environment-updated",
  "system-log-created",
  "log-created",
];

const DEFAULT_REQUEST_TIMEOUT_MS = 10000;

function buildUrl(path) {
  const normalizedPath = path.startsWith("/") ? path : `/${path}`;

  if (!API_BASE_URL) {
    return normalizedPath;
  }

  if (API_BASE_URL.endsWith("/api") && normalizedPath.startsWith("/api/")) {
    return `${API_BASE_URL}${normalizedPath.slice(4)}`;
  }

  return `${API_BASE_URL}${normalizedPath}`;
}

function normalizeWebSocketUrl(rawUrl) {
  if (!rawUrl) {
    return "";
  }

  let url = rawUrl.replace(/\/$/, "");
  if (url.endsWith("/ws")) {
    url = `${url}/stream/events`;
  }

  if (url.startsWith("ws://") || url.startsWith("wss://")) {
    return url;
  }

  if (url.startsWith("http://") || url.startsWith("https://")) {
    const parsed = new URL(url);
    parsed.protocol = parsed.protocol === "https:" ? "wss:" : "ws:";
    return parsed.toString();
  }

  if (url.startsWith("/")) {
    const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
    return `${protocol}//${window.location.host}${url}`;
  }

  return url;
}

function buildWebSocketUrl() {
  const configuredUrl = normalizeWebSocketUrl(DASHBOARD_WS_URL);
  if (configuredUrl) {
    return configuredUrl;
  }

  if (API_BASE_URL && /^https?:\/\//i.test(API_BASE_URL)) {
    const url = new URL(API_BASE_URL);
    url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
    url.pathname = "/ws/stream/events";
    url.search = "";
    url.hash = "";
    return url.toString();
  }

  const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
  return `${protocol}//${window.location.host}/ws/stream/events`;
}

async function request(path, options = {}) {
  const { timeoutMs = DEFAULT_REQUEST_TIMEOUT_MS, ...fetchOptions } = options;
  const controller = typeof AbortController !== "undefined" ? new AbortController() : null;
  const timeoutId =
    controller && timeoutMs > 0
      ? window.setTimeout(() => controller.abort(), timeoutMs)
      : null;

  try {
  const response = await fetch(buildUrl(path), {
    method: "GET",
    headers: {
      Accept: "application/json",
      ...(fetchOptions.body ? { "Content-Type": "application/json" } : {}),
      ...fetchOptions.headers,
    },
    ...fetchOptions,
    signal: fetchOptions.signal || controller?.signal,
    body: fetchOptions.body ? JSON.stringify(fetchOptions.body) : undefined,
  });

  if (!response.ok) {
    const text = await response.text();
    throw new Error(`${response.status} ${response.statusText}${text ? `: ${text}` : ""}`);
  }

  if (response.status === 204) {
    return null;
  }

  return response.json();
  } catch (error) {
    if (error?.name === "AbortError") {
      throw new Error("请求超时，已重新同步座位状态。");
    }
    throw error;
  } finally {
    if (timeoutId) {
      window.clearTimeout(timeoutId);
    }
  }
}

export function getDashboardOverview() {
  return request("/api/dashboard/overview");
}

export function getCurrentSeats() {
  return request("/api/seats/current");
}

export function getLatestEnvironment() {
  return request("/api/environment/latest");
}

export function getRecentLogs(limit = 20) {
  return request(`/api/system-logs/recent?limit=${encodeURIComponent(limit)}`);
}

export function powerOnSeat(seatId, body = {}) {
  return request(`/api/seats/${seatId}/power-on`, {
    method: "POST",
    body,
  });
}

export function powerOffSeat(seatId, body = {}) {
  return request(`/api/seats/${seatId}/power-off`, {
    method: "POST",
    body,
  });
}

export async function simulateEsp32FaceAuth(file, clientId = "web-face-test") {
  const formData = new FormData();
  formData.append("file", file);
  formData.append("clientId", clientId);

  const response = await fetch(buildUrl("/api/esp32cam/face-auth-file"), {
    method: "POST",
    headers: {
      Accept: "application/json",
    },
    body: formData,
  });

  if (!response.ok) {
    const text = await response.text();
    throw new Error(`${response.status} ${response.statusText}${text ? `: ${text}` : ""}`);
  }

  return response.json();
}

export function subscribeToDashboardEvents(onUpdate, onError) {
  const source = new EventSource(buildUrl("/api/stream/events"));

  EVENT_NAMES.forEach((eventName) => {
    source.addEventListener(eventName, (event) => {
      let payload = null;

      try {
        payload = event.data ? JSON.parse(event.data) : null;
      } catch {
        payload = event.data ?? null;
      }

      onUpdate?.(eventName, payload);
    });
  });

  source.onerror = (error) => {
    onError?.(error);
  };

  return source;
}

export function subscribeToDashboardSocket(onUpdate, onError, onOpen) {
  const socket = new WebSocket(buildWebSocketUrl());

  socket.onopen = () => {
    onOpen?.();
  };

  socket.onmessage = (event) => {
    let payload = null;

    try {
      payload = event.data ? JSON.parse(event.data) : null;
    } catch {
      payload = event.data ?? null;
    }

    onUpdate?.(payload);
  };

  socket.onerror = (error) => {
    onError?.(error);
  };

  socket.onclose = (event) => {
    onError?.(event);
  };

  return socket;
}
