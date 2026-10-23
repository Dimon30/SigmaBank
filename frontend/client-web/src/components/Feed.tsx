import { Typography } from '@alfalab/core-components-typography';
import { useNavigate } from 'react-router';
import { Card, ErrorPlate, formatDateTime, Loading, type FeedCard } from '@smartcredit/shared';
import { useFeed, useMarkRead } from '../api';

const KIND_TITLES: Record<FeedCard['kind'], string> = {
  NEXT_STEP: 'Нужно действие',
  OFFER: 'Предложение',
  EVENT: 'По заявке',
  NEWS: 'Новость',
  TIP: 'Совет',
};

/** Персональная лента: под сегмент, отрасль, категорию МСП и стадию заявок клиента. */
export function Feed() {
  const navigate = useNavigate();
  const feed = useFeed();
  const markRead = useMarkRead();

  const open = (card: FeedCard) => {
    if (!card.read) markRead.mutate(card.key);
    if (card.link) navigate(card.link);
  };

  return (
    <Card
      title='Лента'
      aside={feed.data && <span className='sc-muted sc-feed__profile'>Подобрана для: {feed.data.profile.segments.join(' · ')}</span>}
    >
      {feed.isLoading && <Loading text='Подбираем новости и советы…' />}
      {feed.error && <ErrorPlate error={feed.error} />}
      <div className='sc-feed'>
        {feed.data?.cards.map((card) => (
          <article
            key={card.key}
            className={`sc-feed__card sc-feed__card--${card.kind.toLowerCase()} ${card.read ? '' : 'sc-feed__card--unread'}`}
            onClick={() => open(card)}
            role={card.link ? 'link' : undefined}
            tabIndex={card.link ? 0 : undefined}
            onKeyDown={(event) => {
              if (card.link && event.key === 'Enter') { event.preventDefault(); open(card); }
            }}
          >
            <div className='sc-feed__meta'>
              <span className={`sc-feed__kind sc-feed__kind--${card.kind.toLowerCase()}`}>{KIND_TITLES[card.kind]}</span>
              <span className='sc-muted'>{formatDateTime(card.at)}</span>
              {!card.read && <span className='sc-feed__new'>новое</span>}
            </div>
            <Typography.Text view='primary-medium' weight='bold' tag='div'>
              {card.title}
            </Typography.Text>
            <Typography.Text view='primary-small' tag='div'>
              {card.body}
            </Typography.Text>
            <div className='sc-feed__why' title='Почему я это вижу'>
              Почему вы это видите: {card.why.join('; ')}
            </div>
            {card.link && card.linkTitle && <span className='sc-feed__link'>{card.linkTitle} →</span>}
          </article>
        ))}
      </div>
    </Card>
  );
}
