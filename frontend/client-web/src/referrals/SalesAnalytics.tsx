import { Card, formatDateTime } from '@smartcredit/shared';
import { Link } from 'react-router';
import type { ReferralPortfolio } from './api';
import { summarizeReferrals } from './analytics';
import { formatCommission, referralNumber, tariffText } from './presentation';

const percent = new Intl.NumberFormat('ru-RU', { style: 'percent', maximumFractionDigits: 1 });

export function SalesAnalytics({ portfolio, onShowAccrued, onShowPaidOrders, onShowActionRequired }: {
  portfolio: ReferralPortfolio;
  onShowAccrued: () => void;
  onShowPaidOrders: () => void;
  onShowActionRequired: () => void;
}) {
  const summary = summarizeReferrals(portfolio.items);
  const maxCount = Math.max(1, ...summary.distribution.map((group) => group.count));
  return <div className='sc-stack sales-overview' id='sales-overview'>
    <div className='sales-metrics'>
      <section className='sales-earnings' aria-labelledby='sales-earnings-title'>
        <div className='sales-eyebrow'>Ваш результат · за всё время</div>
        <h2 id='sales-earnings-title'>Начислено вознаграждений</h2>
        <strong className='sales-earnings__amount'>{summary.amountsComplete ? formatCommission(summary.accruedRub) : 'Сумма уточняется'}</strong>
        <span>Сделок с начислением: {summary.accrued.length}</span>
        <button type='button' onClick={onShowAccrued}>Посмотреть сделки <span aria-hidden='true'>↗</span></button>
      </section>
      <section className='sales-metric' aria-label='Оплаченные заказы'>
        <span>Оплаченные заказы</span><strong>{summary.paidOrders}</strong>
        <small>С кредитной заявкой</small>
        <button type='button' onClick={onShowPaidOrders} aria-label='Показать оплаченные заказы'>Показать заказы</button>
      </section>
      <section className='sales-metric' aria-label='Активные заявки'>
        <span>Активные заявки</span><strong>{summary.active}</strong><small>От черновика до подписания</small>
      </section>
      <section className='sales-metric' aria-label='Заключённые договоры'>
        <span>Заключённые договоры</span><strong>{summary.contracts}</strong><small>Подписаны или уже выданы</small>
      </section>
      <section className='sales-metric' aria-label='Конверсия в договор'>
        <span>Конверсия в договор</span><strong>{summary.conversion == null ? '—' : percent.format(summary.conversion)}</strong>
        <small>Договоры / все привлечения ({summary.total})</small>
      </section>
    </div>

    <div className='sales-insights'>
      <Card title='Как идут сделки' aside={<span className='sales-caption'>Текущие этапы</span>}>
        <div className='sales-distribution'>
          {summary.distribution.map((group) => <div className='sales-distribution__row' key={group.label}>
            <span>{group.label}</span><strong>{group.count}</strong>
            <div className='sales-distribution__track' aria-hidden='true'>
              <div className={'sales-distribution__bar sales-tone--' + group.tone} style={{ width: `${group.count / maxCount * 100}%` }} />
            </div>
          </div>)}
        </div>
        {summary.actionRequired > 0 && <button className='sales-attention' type='button' onClick={onShowActionRequired}>
          <strong>Ожидают ответа клиента: {summary.actionRequired}</strong>
          <span>Посмотреть заявки <span aria-hidden='true'>→</span></span>
        </button>}
        {!summary.total && <p className='sc-muted'>Результаты появятся, когда клиент создаст кредитную заявку по заказу или примет очное предложение. <Link to='/sales?section=meeting'>Начать очную встречу</Link></p>}
      </Card>
      <Card title='Ваше вознаграждение'>
        <dl className='sales-reward-facts'>
          <div><dt>Среднее начисление за сделку</dt><dd>{summary.averageRewardRub == null ? '—' : formatCommission(summary.averageRewardRub)}</dd></div>
          <div><dt>Перечислено на счёт</dt><dd>Нет данных о выплатах</dd></div>
        </dl>
        <p className='sales-caption'>Начисление фиксируется после подписания кредитного договора. Оно не подтверждает перечисление денег на ваш счёт.</p>
        <div className='sales-tariff'><strong>Тариф вознаграждения</strong><span>{tariffText(portfolio)}</span></div>
        <details className='sales-rewards'>
          <summary>Все начисления <span>{summary.accrued.length}</span></summary>
          {summary.accrued.length ? <ul>{[...summary.accrued].sort((a, b) => b.createdAt.localeCompare(a.createdAt)).map((item) => <li key={item.id}>
            <div><strong>Сделка № {referralNumber(item.id)}</strong><small>Создано {formatDateTime(item.createdAt)}</small></div>
            <strong>{item.rewardRub == null ? 'Сумма уточняется' : formatCommission(item.rewardRub)}</strong>
          </li>)}</ul> : <p className='sc-muted'>Начислений пока нет. После заключения первого договора сумма появится здесь.</p>}
        </details>
      </Card>
    </div>
  </div>;
}
