import { useEffect, useState } from 'react';
import { Typography } from '@alfalab/core-components-typography';
import { apiFetch } from './api/http';

type SystemInfo = { service: string; version: string; schemaVersion: string | null; serverTime: string };

/** Версия сервера и схемы БД в подвале страницы входа: по ней видно, что связка «браузер → nginx → api → БД» работает. */
export function SystemStatus() {
  const [info, setInfo] = useState<SystemInfo | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    apiFetch<SystemInfo>('/system/info')
      .then(setInfo)
      .catch((e: Error) => setError(e.message));
  }, []);

  if (error) {
    return <Typography.Text view='primary-small' color='negative'>Сервер недоступен: {error}</Typography.Text>;
  }
  if (!info) {
    return <Typography.Text view='primary-small' color='secondary'>Подключаемся к серверу…</Typography.Text>;
  }
  return (
    <Typography.Text view='primary-small' color='secondary'>
      Сервер {info.service} v{info.version} · схема БД v{info.schemaVersion}
    </Typography.Text>
  );
}
