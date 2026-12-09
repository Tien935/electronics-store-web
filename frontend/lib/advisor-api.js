const DEFAULT_URL =
  process.env.NEXT_PUBLIC_AI_SERVICE_URL ??
  process.env.NEXT_PUBLIC_API_URL ??
  "http://localhost:8085";
const DEFAULT_PREFIX = process.env.NEXT_PUBLIC_AI_PREFIX ?? "/api/v1";

async function request(endpoint, options = {}) {
  const primaryUrl = `${DEFAULT_URL}${DEFAULT_PREFIX}${endpoint}`;

  try {
    const res = await fetch(primaryUrl, {
      ...options,
      headers: { "Content-Type": "application/json", ...(options.headers ?? {}) },
    });
    if (!res.ok) {
      const text = await res.text().catch(() => "");
      throw new Error(`Lỗi ${res.status}${text ? `: ${text}` : ""}`);
    }
    return res.status === 204 ? null : res.json();
  } catch (err) {
    // Nếu gọi cổng mặc định thất bại và đang trỏ 8080, tự động thử cổng 8085 trực tiếp của ai-service
    if (DEFAULT_URL.includes(":8080")) {
      try {
        const fallbackUrl = `http://localhost:8085/api/v1${endpoint}`;
        const fallbackRes = await fetch(fallbackUrl, {
          ...options,
          headers: { "Content-Type": "application/json", ...(options.headers ?? {}) },
        });
        if (fallbackRes.ok) {
          return fallbackRes.status === 204 ? null : fallbackRes.json();
        }
      } catch {
        // Giữ nguyên lỗi ban đầu
      }
    }
    throw err;
  }
}

export const getChatWelcome = () => request("/chat/welcome");

export const getChatHistory = (sessionId) =>
  request(`/chat/history?session_id=${encodeURIComponent(sessionId)}`);

export const resetChatSession = (sessionId) =>
  request("/chat/reset", {
    method: "POST",
    body: JSON.stringify({ session_id: sessionId }),
  });

export const getQuestions = () => request("/advisor/questions");

export const recommend = (answers) =>
  request("/advisor/recommend", { method: "POST", body: JSON.stringify({ answers }) });

export const sendFeedback = (payload) => {
  const normalized = {
    product_id: payload?.product_id ?? payload?.productId,
    verdict: payload?.verdict ?? payload?.type,
    answers: payload?.answers ?? {},
    ...(payload?.comment ? { comment: payload.comment } : {}),
  };
  return request("/advisor/feedback", {
    method: "POST",
    body: JSON.stringify(normalized),
  });
};
