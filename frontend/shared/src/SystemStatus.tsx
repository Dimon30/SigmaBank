import { useEffect, useState } from 'react';
import { Typography } from '@alfalab/core-components-typography';
import { apiFetch, API_AVAILABLE } from './api/http';

type SystemInfo = { service: string; version: string; schemaVersion: string | null; serverTime: string };

/** Версия сервера и схемы БД в подвале страницы входа: по ней видно, что связка «браузер → nginx → api → БД» работает. */
export function SystemStatus() {
  const [info, setInfo] = useState<SystemInfo | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!API_AVAILABLE) return;
    apiFetch<SystemInfo>('/system/info')
      .then(setInfo)
      .catch((e: Error) => setError(e.message));
  }, []);

  if (!API_AVAILABLE) return <Typography.Text view='primary-small' color='secondary'>Сервер кабинета не подключён. Вход и работа с заявками временно недоступны.</Typography.Text>;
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
