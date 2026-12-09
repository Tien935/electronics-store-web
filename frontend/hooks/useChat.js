"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { streamChat } from "@/lib/chat-stream";
import { resetChatSession } from "@/lib/advisor-api";

export const CHAT_HISTORY_TTL_MS = 5 * 60 * 1000; // 5 phút

const TOOL_LABEL = {
  check_availability: "Đang kiểm tra tình trạng máy…",
  check_inventory: "Đang kiểm tra tình trạng máy…",
  get_product_price: "Đang tra giá…",
  check_order_status: "Đang tra cứu đơn hàng…",
};

const uid = () => Math.random().toString(36).slice(2);
const createSessionId = () => `sess_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 8)}`;

function sanitizeMessagesForStorage(list) {
  if (!Array.isArray(list)) return [];
  return list
    .filter((m) => m && (m.role === "user" || m.role === "assistant") && (m.content || m.sources?.length))
    .map((m) => ({
      id: m.id || uid(),
      role: m.role,
      content: m.content || "",
      ...(m.error ? { error: true } : {}),
      ...(Array.isArray(m.sources) && m.sources.length > 0 ? { sources: m.sources } : {}),
    }));
}

// seedHistory: các tin nhắn có sẵn (vd: kết quả tư vấn) gửi kèm làm ngữ cảnh, không hiện trong khung chat
export function useChat(seedHistory = [], options = {}) {
  const {
    storageKey = "techmart_chat_session",
    ttlMs = CHAT_HISTORY_TTL_MS,
    onAutoReset,
  } = options;

  const [messages, setMessages] = useState([]);
  const [loading, setLoading] = useState(false);
  const [sessionId, setSessionId] = useState(null);
  const [lastActivityAt, setLastActivityAt] = useState(null);
  const [autoResetNotice, setAutoResetNotice] = useState("");
  const [hydrated, setHydrated] = useState(false);

  const abortRef = useRef(null);
  const onAutoResetRef = useRef(onAutoReset);

  useEffect(() => {
    onAutoResetRef.current = onAutoReset;
  }, [onAutoReset]);

  // Khôi phục lịch sử chat nếu vẫn còn trong hạn 5 phút
  useEffect(() => {
    if (typeof window === "undefined") return;
    let active = true;
    const timer = window.setTimeout(() => {
      if (!active) return;
      try {
        const raw = window.localStorage.getItem(storageKey);
        if (raw) {
          const parsed = JSON.parse(raw);
          const savedAt = Number(parsed?.lastActivityAt || 0);
          const savedMsgs = sanitizeMessagesForStorage(parsed?.messages);
          const elapsed = Date.now() - savedAt;

          if (savedAt > 0 && elapsed < ttlMs) {
            setSessionId(parsed.sessionId || createSessionId());
            setMessages(savedMsgs);
            setLastActivityAt(savedAt);
            setHydrated(true);
            return;
          }

          // Quá 5 phút không phản hồi/hoạt động -> tự tạo cuộc trò chuyện mới
          window.localStorage.removeItem(storageKey);
          if (savedMsgs.length > 0) {
            if (parsed?.sessionId) {
              resetChatSession(parsed.sessionId).catch(() => {});
            }
            setAutoResetNotice("Cuộc trò chuyện trước đã tự làm mới sau 5 phút không hoạt động.");
            onAutoResetRef.current?.();
          }
        }
      } catch {
        // ignore storage errors
      }

      setSessionId(createSessionId());
      setMessages([]);
      setLastActivityAt(Date.now());
      setHydrated(true);
    }, 0);

    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [storageKey, ttlMs]);

  // Đồng bộ vào localStorage
  useEffect(() => {
    if (!hydrated || typeof window === "undefined" || !sessionId) return;
    try {
      const payload = {
        sessionId,
        messages: sanitizeMessagesForStorage(messages),
        lastActivityAt: lastActivityAt || Date.now(),
      };
      window.localStorage.setItem(storageKey, JSON.stringify(payload));
    } catch {
      // ignore storage quota errors
    }
  }, [hydrated, storageKey, sessionId, messages, lastActivityAt]);

  // Hẹn giờ tự tạo trò chuyện mới nếu sau 5 phút không có phản hồi/hoạt động
  useEffect(() => {
    if (!hydrated || loading || messages.length === 0 || !lastActivityAt) return;

    const remaining = ttlMs - (Date.now() - lastActivityAt);
    const triggerAutoReset = () => {
      const oldSession = sessionId;
      if (oldSession) {
        resetChatSession(oldSession).catch(() => {});
      }
      const nextSession = createSessionId();
      const now = Date.now();
      setSessionId(nextSession);
      setMessages([]);
      setLastActivityAt(now);
      setAutoResetNotice("Đã tự động tạo cuộc trò chuyện mới sau 5 phút không có phản hồi.");
      if (typeof window !== "undefined") {
        try {
          window.localStorage.setItem(
            storageKey,
            JSON.stringify({ sessionId: nextSession, messages: [], lastActivityAt: now }),
          );
        } catch {
          // ignore
        }
      }
      onAutoResetRef.current?.();
    };

    if (remaining <= 0) {
      triggerAutoReset();
      return;
    }

    const timer = window.setTimeout(triggerAutoReset, remaining);
    return () => window.clearTimeout(timer);
  }, [hydrated, loading, messages.length, lastActivityAt, ttlMs, sessionId, storageKey]);

  const touchActivity = useCallback(() => {
    setLastActivityAt(Date.now());
  }, []);

  const send = useCallback(
    async (text) => {
      const message = text.trim();
      if (!message || loading) return;

      const activeSessionId = sessionId || createSessionId();
      if (!sessionId) setSessionId(activeSessionId);

      setAutoResetNotice("");
      setLastActivityAt(Date.now());

      const history = [
        ...seedHistory,
        ...messages
          .filter((m) => !m.error && m.content)
          .map((m) => ({ role: m.role, content: m.content })),
      ];

      const replyId = uid();
      setMessages((prev) => [
        ...prev,
        { id: uid(), role: "user", content: message },
        { id: replyId, role: "assistant", content: "" },
      ]);
      setLoading(true);

      const patch = (fn) =>
        setMessages((prev) => prev.map((m) => (m.id === replyId ? fn(m) : m)));

      const ctrl = new AbortController();
      abortRef.current = ctrl;

      try {
        await streamChat(
          message,
          history,
          (e) => {
            setLastActivityAt(Date.now());
            if (e.type === "sources") patch((m) => ({ ...m, sources: e.data }));
            else if (e.type === "tool")
              patch((m) => ({ ...m, toolStatus: TOOL_LABEL[e.data.name] ?? "Đang xử lý…" }));
            else if (e.type === "token")
              patch((m) => ({ ...m, content: m.content + e.data, toolStatus: null }));
            else if (e.type === "error")
              patch((m) => ({ ...m, content: e.data, error: true, toolStatus: null }));
          },
          ctrl.signal,
          activeSessionId,
        );
      } catch (err) {
        if (err.name !== "AbortError")
          patch((m) => ({
            ...m,
            content: "Không kết nối được trợ lý. Bạn thử lại sau nhé.",
            error: true,
            toolStatus: null,
          }));
      } finally {
        patch((m) => ({ ...m, toolStatus: null }));
        setLastActivityAt(Date.now());
        setLoading(false);
      }
    },
    [messages, loading, seedHistory, sessionId],
  );

  const stop = useCallback(() => abortRef.current?.abort(), []);

  const reset = useCallback(() => {
    abortRef.current?.abort();
    const oldSession = sessionId;
    if (oldSession) {
      resetChatSession(oldSession).catch(() => {});
    }
    const nextSession = createSessionId();
    const now = Date.now();
    setSessionId(nextSession);
    setMessages([]);
    setLoading(false);
    setLastActivityAt(now);
    setAutoResetNotice("");
    if (typeof window !== "undefined") {
      try {
        window.localStorage.setItem(
          storageKey,
          JSON.stringify({ sessionId: nextSession, messages: [], lastActivityAt: now }),
        );
      } catch {
        // ignore
      }
    }
  }, [sessionId, storageKey]);

  const dismissNotice = useCallback(() => setAutoResetNotice(""), []);

  return {
    messages,
    loading,
    sessionId,
    lastActivityAt,
    autoResetNotice,
    hydrated,
    send,
    stop,
    reset,
    touchActivity,
    dismissNotice,
  };
}
