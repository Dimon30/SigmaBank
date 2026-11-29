import { Plate } from '@alfalab/core-components-plate';
import { Spinner } from '@alfalab/core-components-spinner';
import { Status } from '@alfalab/core-components-status';
import { Typography } from '@alfalab/core-components-typography';
import type { ReactNode } from 'react';
import { ApiError } from '../api/http';
import type { ApplicationStatus } from '../api/types';

export function Page({ title, subtitle, actions, children }: { title: string; subtitle?: ReactNode; actions?: ReactNode; children: ReactNode }) {
  return (
    <main className='sc-page'>
      <div className='sc-page__head'>
        <div>
          <Typography.TitleResponsive tag='h1' view='medium' font='system' weight='bold'>
            {title}
          </Typography.TitleResponsive>
          {subtitle && (
            <Typography.Text view='primary-medium' color='secondary' tag='p' className='sc-page__subtitle'>
              {subtitle}
            </Typography.Text>
          )}
        </div>
        {actions && <div className='sc-page__actions'>{actions}</div>}
      </div>
      {children}
    </main>
  );
}

export function Card({ title, children, className, aside }: { title?: ReactNode; children: ReactNode; className?: string; aside?: ReactNode }) {
  return (
    <section className={`sc-card ${className ?? ''}`}>
      {(title || aside) && (
        <div className='sc-card__head'>
          {title && (
            <Typography.Title tag='h2' view='xsmall' font='system' weight='bold'>
              {title}
            </Typography.Title>
          )}
          {aside}
        </div>
      )}
      {children}
    </section>
  );
}

export function Loading({ text = 'Загружаем…', fullscreen = false }: { text?: string; fullscreen?: boolean }) {
  return (
    <div className={fullscreen ? 'sc-loading sc-loading--screen' : 'sc-loading'} role='status'>
      <Spinner visible preset={24} />
      <Typography.Text view='primary-medium' color='secondary'>
        {text}
      </Typography.Text>
    </div>
  );
}

export function ErrorPlate({ error, title = 'Не получилось' }: { error: unknown; title?: string }) {
  const message = error instanceof ApiError || error instanceof Error ? error.message : 'Неизвестная ошибка';
  return (
    <Plate view='negative' title={title}>
      {message}
    </Plate>
  );
}

/** Ряд «подпись — значение» для карточек сведений. */
export function Fact({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className='sc-fact'>
      <Typography.Text view='primary-small' color='secondary'>
        {label}
      </Typography.Text>
      <Typography.Text view='primary-medium' tag='div'>
        {children ?? '—'}
      </Typography.Text>
    </div>
  );
}

const STATUS_COLORS: Record<ApplicationStatus, 'green' | 'orange' | 'red' | 'blue' | 'grey' | 'teal' | 'purple'> = {
  DRAFT: 'grey',
  SUBMITTED: 'blue',
  CHECKING: 'blue',
  ENRICHMENT: 'blue',
  SCORING: 'blue',
  MANUAL_REVIEW: 'purple',
  INFO_REQUESTED: 'orange',
  APPROVED: 'green',
  COUNTER_OFFER: 'teal',
  REJECTED: 'red',
  OFFER_ACCEPTED: 'blue',
  SIGNED: 'blue',
  ISSUED: 'green',
  DECLINED: 'grey',
  CANCELLED: 'grey',
};

export function StatusBadge({ status, title }: { status: ApplicationStatus; title: string }) {
  return (
    <Status view='soft' color={STATUS_COLORS[status]}>
      {title}
    </Status>
  );
}
