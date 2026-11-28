import { EventStreamContentType, fetchEventSource } from '@microsoft/fetch-event-source';
import { useQueryClient } from '@tanstack/react-query';
import { API_BASE } from '../api/http';
import { useEffect, useState } from 'react';

/** Событие из потока: достаточно, чтобы понять, какие данные обновить. */
export interface StreamEvent {
  eventId: number;
  applicationId: string;
  type: string;
  toStatus: string | null;
  at: string;
}

class FatalStreamError extends Error {}

/**
 * Сквозная видимость: подписка на SSE-поток сервера.
 * Токен передаётся в заголовке (стандартный EventSource так не умеет); после обрыва библиотека
 * переподключается и передаёт Last-Event-ID — сервер дочитывает пропущенное из журнала.
 */
export function useEventStream(token: string | null, onEvent?: (e: StreamEvent) => void): boolean {
  const queryClient = useQueryClient();
  const [connected, setConnected] = useState(false);

  useEffect(() => {
    if (!token) return;
    const controller = new AbortController();
    void fetchEventSource(`${API_BASE}/events/stream`, {
      headers: { Authorization: `Bearer ${token}` },
      signal: controller.signal,
      openWhenHidden: true,
      async onopen(response) {
        if (response.ok && response.headers.get('content-type')?.startsWith(EventStreamContentType)) {
          setConnected(true);
          return;
        }
        if (response.status === 401 || response.status === 403) throw new FatalStreamError('Нет доступа к потоку событий');
        throw new Error(`Поток событий недоступен: HTTP ${response.status}`);
      },
      onmessage(message) {
        if (message.event !== 'application-event') return;
        const event = JSON.parse(message.data) as StreamEvent;
        void queryClient.invalidateQueries({ queryKey: ['application', event.applicationId] });
        if (event.type.startsWith('SALES_')) {
          void queryClient.invalidateQueries({ queryKey: ['sales-grant', event.applicationId] });
        }
        void queryClient.invalidateQueries({ queryKey: ['applications'] });
        void queryClient.invalidateQueries({ queryKey: ['feed'] });
        void queryClient.invalidateQueries({ queryKey: ['bank'] });
        onEvent?.(event);
      },
      onclose() {
        setConnected(false);
        throw new Error('Поток закрыт сервером — переподключаемся');
      },
      onerror(error) {
        setConnected(false);
        if (error instanceof FatalStreamError) throw error;
        return 3_000;
      },
    }).catch(() => setConnected(false));
    return () => controller.abort();
  }, [token, queryClient, onEvent]);

  return connected;
}
