import { EventStreamContentType, fetchEventSource } from '@microsoft/fetch-event-source';
import { useQueryClient } from '@tanstack/react-query';
import { API_BASE } from '../api/http';
import { useEffect, useRef, useState } from 'react';
import { isRecord } from '../api/validation';

/** Событие из потока: достаточно, чтобы понять, какие данные обновить. */
export interface StreamEvent {
  eventId: number;
  applicationId: string;
  type: string;
  toStatus: string | null;
  at: string;
}

class FatalStreamError extends Error {}

function isStreamEvent(value: unknown): value is StreamEvent {
  return isRecord(value)
    && typeof value['eventId'] === 'number' && Number.isSafeInteger(value['eventId']) && value['eventId'] > 0
    && typeof value['applicationId'] === 'string' && value['applicationId'].trim().length > 0
    && typeof value['type'] === 'string' && value['type'].trim().length > 0
    && (value['toStatus'] === null || typeof value['toStatus'] === 'string')
    && typeof value['at'] === 'string' && Number.isFinite(Date.parse(value['at']));
}

/**
 * Сквозная видимость: подписка на SSE-поток сервера.
 * Токен передаётся в заголовке (стандартный EventSource так не умеет); после обрыва библиотека
 * переподключается и передаёт Last-Event-ID — сервер дочитывает пропущенное из журнала.
 */
export function useEventStream(token: string | null, onEvent?: (e: StreamEvent) => void): boolean {
  const queryClient = useQueryClient();
  const [connected, setConnected] = useState(false);
  const generation = useRef(0);
  const onEventRef = useRef(onEvent);
  onEventRef.current = onEvent;

  useEffect(() => {
    const currentGeneration = ++generation.current;
    const isCurrent = () => generation.current === currentGeneration;
    setConnected(false);
    if (!token) return;
    const controller = new AbortController();
    void fetchEventSource(`${API_BASE}/events/stream`, {
      headers: { Authorization: `Bearer ${token}` },
      signal: controller.signal,
      openWhenHidden: true,
      async onopen(response) {
        if (response.ok && response.headers.get('content-type')?.startsWith(EventStreamContentType)) {
          if (isCurrent()) setConnected(true);
          return;
        }
        if (response.status === 401 || response.status === 403) throw new FatalStreamError('Нет доступа к потоку событий');
        throw new Error(`Поток событий недоступен: HTTP ${response.status}`);
      },
      onmessage(message) {
        if (!isCurrent()) return;
        if (message.event !== 'application-event') return;
        let payload: unknown;
        try { payload = JSON.parse(message.data); } catch { return; }
        if (!isStreamEvent(payload)) return;
        const event = payload;
        void queryClient.invalidateQueries({ queryKey: ['application', event.applicationId] });
        void queryClient.invalidateQueries({ queryKey: ['applications'] });
        void queryClient.invalidateQueries({ queryKey: ['feed'] });
        void queryClient.invalidateQueries({ queryKey: ['bank'] });
        try { onEventRef.current?.(event); } catch { /* A screen callback must not break the shared event stream. */ }
      },
      onclose() {
        if (isCurrent()) setConnected(false);
        throw new Error('Поток закрыт сервером — переподключаемся');
      },
      onerror(error) {
        if (isCurrent()) setConnected(false);
        if (error instanceof FatalStreamError) throw error;
        return 3_000;
      },
    }).catch(() => { if (isCurrent()) setConnected(false); });
    return () => {
      controller.abort();
      if (generation.current === currentGeneration) generation.current += 1;
    };
  }, [token, queryClient]);

  return connected;
}
