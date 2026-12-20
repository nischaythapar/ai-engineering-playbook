import type {
  AdminUserDto,
  AuthUserDto,
  CreateUserRequest,
  InstrumentDto,
  OrderBookResponseDto,
  OrderListResponseDto,
  OrderResponseDto,
  OrderStatus,
  ProblemDetailDto,
  SubmitOrderRequest,
  SubmitOrderResult,
  TradeHistoryResponseDto,
} from "../types/api.ts";

export class ApiError extends Error {
  readonly status: number;
  readonly problem: ProblemDetailDto;
  readonly retryAfter: string | null;

  constructor(status: number, problem: ProblemDetailDto, retryAfter: string | null = null) {
    super(problem.detail ?? problem.title ?? `Request failed with HTTP ${status}`);
    this.name = "ApiError";
    this.status = status;
    this.problem = problem;
    this.retryAfter = retryAfter;
  }
}

let unauthorizedHandler: (() => void) | null = null;

export function setUnauthorizedHandler(handler: (() => void) | null): void {
  unauthorizedHandler = handler;
}

function readCsrfCookie(): string | null {
  const match = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
  return match?.[1] ? decodeURIComponent(match[1]) : null;
}

async function requestJson<T>(
  path: string,
  init: RequestInit = {},
  notifyUnauthorized = true,
): Promise<{ data: T; headers: Headers; status: number }> {
  const method = (init.method ?? "GET").toUpperCase();
  const isMutating = method === "POST" || method === "PUT" || method === "PATCH" || method === "DELETE";
  const csrf = isMutating ? readCsrfCookie() : null;

  let response: Response;
  try {
    response = await fetch(path, {
      ...init,
      credentials: "same-origin",
      headers: {
        Accept: "application/json, application/problem+json",
        ...(csrf ? { "X-XSRF-TOKEN": csrf } : {}),
        ...init.headers,
      },
    });
  } catch (err) {
    throw new ApiError(0, {
      status: 0,
      title: "Backend Unreachable",
      detail: err instanceof Error ? err.message : "Could not connect to exchange API.",
      errorCode: "NETWORK_UNAVAILABLE",
    });
  }

  const contentType = response.headers.get("content-type") ?? "";
  const isJson = contentType.includes("json");

  if (!response.ok) {
    if (response.status === 401 && notifyUnauthorized && unauthorizedHandler) {
      unauthorizedHandler();
    }
    const retryAfter = response.headers.get("Retry-After");
    if (isJson) {
      const problem = (await response.json()) as ProblemDetailDto;
      throw new ApiError(
        response.status,
        { ...problem, status: problem.status ?? response.status },
        retryAfter,
      );
    }
    throw new ApiError(
      response.status,
      {
        status: response.status,
        title: response.statusText || "Request Failed",
        detail: `HTTP ${response.status} from ${path}`,
      },
      retryAfter,
    );
  }

  if (response.status === 204) {
    return { data: undefined as T, headers: response.headers, status: response.status };
  }
  const data = (await response.json()) as T;
  return { data, headers: response.headers, status: response.status };
}

export async function fetchCsrf(): Promise<void> {
  await requestJson<void>("/v1/auth/csrf", { method: "GET" }, false);
}

export async function fetchMe(): Promise<AuthUserDto> {
  const { data } = await requestJson<AuthUserDto>("/v1/auth/me", { method: "GET" }, false);
  return data;
}

export async function login(username: string, password: string): Promise<AuthUserDto> {
  if (!readCsrfCookie()) {
    await fetchCsrf();
  }
  const { data } = await requestJson<AuthUserDto>(
    "/v1/auth/login",
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username, password }),
    },
    false,
  );
  // Refresh CSRF cookie after session rotation (AUTH_DESIGN.md v1.1 M1).
  await fetchCsrf();
  return data;
}

export async function logout(): Promise<void> {
  await requestJson<void>("/v1/auth/logout", { method: "POST" }, false);
  await fetchCsrf();
}

export async function listAdminUsers(): Promise<readonly AdminUserDto[]> {
  const { data } = await requestJson<readonly AdminUserDto[]>("/v1/admin/users");
  return data;
}

export async function createAdminUser(body: CreateUserRequest): Promise<AdminUserDto> {
  const { data } = await requestJson<AdminUserDto>("/v1/admin/users", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  return data;
}

export async function disableAdminUser(userId: string): Promise<AdminUserDto> {
  const { data } = await requestJson<AdminUserDto>(
    `/v1/admin/users/${encodeURIComponent(userId)}/disable`,
    { method: "POST" },
  );
  return data;
}

export async function enableAdminUser(userId: string): Promise<AdminUserDto> {
  const { data } = await requestJson<AdminUserDto>(
    `/v1/admin/users/${encodeURIComponent(userId)}/enable`,
    { method: "POST" },
  );
  return data;
}

export async function resetAdminUserPassword(userId: string, newPassword: string): Promise<void> {
  await requestJson<void>(
    `/v1/admin/users/${encodeURIComponent(userId)}/reset-password`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ newPassword }),
    },
  );
}

export async function fetchInstruments(): Promise<readonly InstrumentDto[]> {
  const { data } = await requestJson<readonly InstrumentDto[]>("/v1/instruments");
  return data;
}

export async function fetchOrderBook(
  symbol: string,
  depth: number,
  signal?: AbortSignal,
): Promise<OrderBookResponseDto> {
  const { data } = await requestJson<OrderBookResponseDto>(
    `/v1/instruments/${encodeURIComponent(symbol)}/order-book?depth=${encodeURIComponent(String(depth))}`,
    { signal },
  );
  return data;
}

export async function fetchTrades(
  symbol: string,
  limit = 50,
  cursor?: string | null,
  signal?: AbortSignal,
): Promise<TradeHistoryResponseDto> {
  const params = new URLSearchParams({ limit: String(limit) });
  if (cursor) {
    params.set("cursor", cursor);
  }
  const { data } = await requestJson<TradeHistoryResponseDto>(
    `/v1/instruments/${encodeURIComponent(symbol)}/trades?${params.toString()}`,
    { signal },
  );
  return data;
}

export async function submitOrder(
  _traderId: string,
  body: SubmitOrderRequest,
): Promise<SubmitOrderResult> {
  const { data, headers } = await requestJson<OrderResponseDto>("/v1/orders", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  return {
    order: data,
    idempotentReplay: headers.get("Idempotent-Replay") === "true",
  };
}

export async function cancelOrder(_traderId: string, orderId: string): Promise<OrderResponseDto> {
  const { data } = await requestJson<OrderResponseDto>(
    `/v1/orders/${encodeURIComponent(orderId)}/cancel`,
    { method: "POST" },
  );
  return data;
}

export async function fetchOrder(
  _traderId: string,
  orderId: string,
  includeEvents = true,
): Promise<OrderResponseDto> {
  const { data } = await requestJson<OrderResponseDto>(
    `/v1/orders/${encodeURIComponent(orderId)}?includeEvents=${String(includeEvents)}`,
  );
  return data;
}

export async function fetchOrders(
  _traderId: string,
  options: {
    readonly symbol?: string;
    readonly statuses?: readonly OrderStatus[];
    readonly limit?: number;
    readonly cursor?: string | null;
  } = {},
  signal?: AbortSignal,
): Promise<OrderListResponseDto> {
  const params = new URLSearchParams();
  if (options.symbol) {
    params.set("symbol", options.symbol);
  }
  if (options.statuses && options.statuses.length > 0) {
    params.set("status", options.statuses.join(","));
  }
  if (options.limit !== undefined) {
    params.set("limit", String(options.limit));
  }
  if (options.cursor) {
    params.set("cursor", options.cursor);
  }
  const qs = params.toString();
  const { data } = await requestJson<OrderListResponseDto>(
    qs ? `/v1/orders?${qs}` : "/v1/orders",
    { signal },
  );
  return data;
}
