import { Typography } from '@alfalab/core-components-typography';
import { formatDateTime, type ProgressStep, type TimelineItem } from '@smartcredit/shared';

/** Шаги заявки глазами клиента: что пройдено, где сейчас, что впереди. */
export function ProgressTracker({ steps }: { steps: ProgressStep[] }) {
  return (
    <ol className='sc-progress'>
      {steps.map((s, i) => (
        <li key={s.key} className={`sc-progress__step sc-progress__step--${s.state.toLowerCase()}`}>
          <span className='sc-progress__dot'>{s.state === 'DONE' ? '✓' : s.state === 'FAILED' ? '×' : i + 1}</span>
          <span className='sc-progress__title'>{s.title}</span>
        </li>
      ))}
    </ol>
  );
}

export function Timeline({ items }: { items: TimelineItem[] }) {
  if (!items.length) return null;
  return (
    <ul className='sc-timeline'>
      {[...items].reverse().map((item) => (
        <li key={item.id} className='sc-timeline__item'>
          <span className='sc-timeline__dot' />
          <div>
            <Typography.Text view='primary-medium' weight='medium' tag='div'>
              {item.title}
            </Typography.Text>
            {item.description && (
              <Typography.Text view='primary-small' tag='div'>
                {item.description}
              </Typography.Text>
            )}
            <Typography.Text view='primary-small' color='secondary' tag='div'>
              {formatDateTime(item.at)} · {item.actor}
            </Typography.Text>
          </div>
        </li>
      ))}
    </ul>
  );
}
