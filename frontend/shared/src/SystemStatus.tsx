import { Button } from '@alfalab/core-components-button';
import { Typography } from '@alfalab/core-components-typography';
import type { QueryStatus } from '@tanstack/react-query';
import { API_AVAILABLE } from './api/http';

export function SystemStatus({ status, onRetry }: { status: QueryStatus | 'paused'; onRetry: () => void }) {
  if (API_AVAILABLE && status === 'success') return null;

  let message = 'Загружаем список для быстрого входа…';
  if (!API_AVAILABLE) {
    message = 'Сервер кабинета не подключён. Вход и работа с заявками временно недоступны.';
  } else if (status === 'paused') {
    message = 'Нет подключения к сети. Список загрузится, когда связь восстановится.';
  } else if (status === 'error') {
    message = 'Не удалось загрузить список для быстрого входа.';
  }

  const unavailable = !API_AVAILABLE || status === 'paused' || status === 'error';
  return (
    <div className={unavailable ? 'sc-login__status sc-error-message' : 'sc-login__status'} role='status'>
      <Typography.Text view='primary-small' color={unavailable ? 'negative' : 'secondary'}>
        {message}
      </Typography.Text>
      {API_AVAILABLE && status === 'error' && (
        <Button view='secondary' size={32} onClick={onRetry}>Повторить загрузку</Button>
      )}
    </div>
  );
}
