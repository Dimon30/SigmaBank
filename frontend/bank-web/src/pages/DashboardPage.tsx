import { Typography } from '@alfalab/core-components-typography';
import { useState } from 'react';
import { Card, ErrorPlate, formatDateTime, formatMoney, formatNumber, Loading, Page, type DashboardData } from '@smartcredit/shared';
import { useDashboard } from '../api';

const PERIODS = [7, 30, 90];

const pct = (x: number | null | undefined) => (x == null ? '—' : `${(Math.round(x * 1000) / 10).toString().replace('.', ',')}%`);

const duration = (seconds: number | null | undefined) =>
  seconds == null ? '—' : seconds < 60 ? `${seconds} с` : seconds < 7200 ? `${Math.round(seconds / 60)} мин` : `${Math.round(seconds / 3600)} ч`;

/** Дашборд руководителя: воронка, автоматизация решений, SLA, продукты, источники и причины. */
export function DashboardPage() {
  const [days, setDays] = useState(30);
  const { data, isLoading, error } = useDashboard(days);

  return (
    <Page
      title='Дашборд кредитного конвейера'
      subtitle={data ? `Активность за последние ${days} дн. · обновлено ${formatDateTime(data.generatedAt)}` : 'Воронка и SLA'}
      actions={
        <div className='sc-queue-tabs'>
          {PERIODS.map((p) => (
            <button key={p} type='button' className={`sc-queue-tab ${p === days ? 'sc-queue-tab--active' : ''}`} onClick={() => setDays(p)}>
              {p} дн.
            </button>
          ))}
        </div>
      }
    >
      {isLoading && <Loading />}
      {error && <ErrorPlate error={error} />}
      {data && <Content d={data} />}
    </Page>
  );
}

function Content({ d }: { d: DashboardData }) {
  const first = d.funnel[0]?.count ?? 0;
  const maxReason = Math.max(1, ...d.reasons.map((r) => r.count));
  return (
    <div className='sc-stack'>
      <div className='sc-kpis'>
        <Kpi title='Заявок отправлено' value={formatNumber(d.submitted)} note={`решение получили ${d.decided}`} />
        <Kpi
          title='Решений без участия специалиста'
          value={pct(d.autoDecisionShare)}
          note={`${d.autoDecided} из ${d.decided} · медиана ${duration(d.medianAutoDecisionSeconds)}`}
        />
        <Kpi title='Одобрено' value={pct(d.approvalShare)} note={`в том числе на других условиях — ${d.counterOffers}, отказов — ${d.rejected}`} />
        <Kpi
          title='Ручное решение'
          value={d.medianManualDecisionMinutes == null ? '—' : duration(d.medianManualDecisionMinutes * 60)}
          note='медиана от отправки до решения специалиста'
        />
        <Kpi
          title='Ждут специалиста'
          value={formatNumber(d.now.waitingSpecialist)}
          note={d.now.overdue > 0 ? `просрочено по SLA (8 ч): ${d.now.overdue}` : 'SLA 8 часов — просрочек нет'}
          tone={d.now.overdue > 0 ? 'warn' : 'ok'}
        />
        <Kpi title='В конвейере сейчас' value={formatNumber(d.now.inConveyor)} note={`ждут ответа клиента — ${d.now.waitingClient}`} />
        <Kpi title='Выдано' value={formatMoney(d.issuedAmount)} note={`кредитов: ${d.issuedCount}`} money />
      </div>
      <Card title='Путь заявки от черновика до выдачи'>
        <Typography.Text view='primary-small' color='secondary' tag='p'>
          Когорта — заявки, созданные за выбранный период. Каждый шаг считает уникальные заявки этой когорты; недавние заявки ещё могут не успеть получить решение или выдачу. Открытие проверки собирается с момента включения аналитики.
        </Typography.Text>
        <ul className='sc-funnel sc-funnel--counts'>
          {d.productFunnel.map((s) => (
            <li key={s.title} className='sc-funnel__row'>
              <span className='sc-funnel__title'>{s.title}</span>
              <span className='sc-funnel__count'>{formatNumber(s.count)}</span>
            </li>
          ))}
        </ul>
      </Card>
      <Card title='Почему клиенты отказались от предложения'>
        {d.declineReasons.length === 0 ? (
          <Typography.Text view='primary-medium' color='secondary'>За период причин пока нет</Typography.Text>
        ) : (
          <ul className='sc-funnel sc-funnel--counts'>
            {d.declineReasons.map((r) => (
              <li key={r.code} className='sc-funnel__row'>
                <span className='sc-funnel__title'>{r.title}</span>
                <span className='sc-funnel__count'>{formatNumber(r.count)}</span>
              </li>
            ))}
          </ul>
        )}
      </Card>


      <Card title='Воронка'>
        <ul className='sc-funnel'>
          {d.funnel.map((s) => {
            const share = first > 0 ? s.count / first : 0;
            return (
              <li key={s.title} className='sc-funnel__row'>
                <span className='sc-funnel__title'>{s.title}</span>
                <span className='sc-funnel__bar'>
                  <span style={{ width: `${Math.max(share * 100, s.count > 0 ? 2 : 0)}%` }} />
                </span>
                <span className='sc-funnel__count'>{formatNumber(s.count)}</span>
                <span className='sc-funnel__share'>{first > 0 ? pct(share) : '—'}</span>
              </li>
            );
          })}
        </ul>
      </Card>

      <div className='sc-grid sc-grid--2'>
        <Card title='Продукты'>
          <table className='sc-table'>
            <thead>
              <tr>
                <th>Продукт</th>
                <th>Заявок</th>
                <th>Одобрено</th>
                <th>Запрошено</th>
                <th>Ставка</th>
              </tr>
            </thead>
            <tbody>
              {d.products.map((p) => (
                <tr key={p.name}>
                  <td>{p.name}</td>
                  <td>{p.applications}</td>
                  <td>{p.approved}</td>
                  <td>{formatMoney(p.requestedAmount)}</td>
                  <td>{p.averageRate == null ? '—' : `${p.averageRate}%`}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
        <Card title='Внешние источники'>
          <table className='sc-table'>
            <thead>
              <tr>
                <th>Источник</th>
                <th>Заявок</th>
                <th>Ответил</th>
                <th>Время</th>
              </tr>
            </thead>
            <tbody>
              {d.sources.map((s) => (
                <tr key={s.source}>
                  <td>{s.title}</td>
                  <td>{s.calls}</td>
                  <td className={s.unavailable > 0 ? 'sc-neg' : 'sc-pos'}>
                    {pct(s.availability)}
                    {s.unavailable > 0 && <span className='sc-small'> · не ответил: {s.unavailable}</span>}
                  </td>
                  <td>{s.averageLatencyMs == null ? '—' : `${formatNumber(s.averageLatencyMs)} мс`}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      </div>

      <Card title='Почему заявки не получили автоматического одобрения'>
        {d.reasons.length === 0 ? (
          <Typography.Text view='primary-medium' color='secondary'>
            За период таких заявок нет
          </Typography.Text>
        ) : (
          <ul className='sc-funnel'>
            {d.reasons.map((r) => (
              <li key={r.code} className='sc-funnel__row sc-funnel__row--reason'>
                <span className='sc-funnel__title'>{r.title}</span>
                <span className='sc-funnel__bar sc-funnel__bar--reason'>
                  <span style={{ width: `${(r.count / maxReason) * 100}%` }} />
                </span>
                <span className='sc-funnel__count'>{r.count}</span>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </div>
  );
}

function Kpi({ title, value, note, tone, money }: { title: string; value: string; note?: string; tone?: 'ok' | 'warn'; money?: boolean }) {
  return (
    <div className={`sc-kpi ${tone ? `sc-kpi--${tone}` : ''}`}>
      <span className='sc-kpi__title'>{title}</span>
      <span className={`sc-kpi__value${money ? ' sc-kpi__value--money' : ''}`}>{value}</span>
      {note && <span className='sc-kpi__note'>{note}</span>}
    </div>
  );
}
