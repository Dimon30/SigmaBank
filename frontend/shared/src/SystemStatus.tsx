import { useEffect, useState } from 'react';
import { Typography } from '@alfalab/core-components-typography';
import { apiFetch, API_AVAILABLE } from './api/http';
import { isRecord, isNullableString } from './api/validation';

type SystemInfo = { service: string; version: string; schemaVersion: string | null; serverTime: string };

function systemInfo(value: unknown): SystemInfo {
  if (!isRecord(value) || typeof value['service'] !== 'string' || typeof value['version'] !== 'string'
    || !isNullableString(value['schemaVersion']) || typeof value['serverTime'] !== 'string'
    || !Number.isFinite(Date.parse(value['serverTime']))) throw new Error('Некорректный ответ сервера');
  return { service: value['service'], version: value['version'], schemaVersion: value['schemaVersion'], serverTime: value['serverTime'] };
}

/** Сообщает о подключении и сбоях на странице входа. */
export function SystemStatus() {
  const [info, setInfo] = useState<SystemInfo | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!API_AVAILABLE) return;
    apiFetch('/system/info', systemInfo)
      .then(setInfo)
      .catch((e: Error) => setError(e.message));
  }, []);

  if (info && !error) return null;

  let message = 'Подключаемся к серверу…';
  if (!API_AVAILABLE) {
    message = 'Сервер кабинета не подключён. Вход и работа с заявками временно недоступны.';
  } else if (error) {
    message = `Сервер недоступен: ${error}`;
  }

  return (
    <footer className='sc-login__footer'>
      <Typography.Text view='primary-small' color={error ? 'negative' : 'secondary'}>
        {message}
      </Typography.Text>
    </footer>
  );
}
