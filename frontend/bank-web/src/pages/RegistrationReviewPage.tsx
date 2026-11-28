import { Button } from '@alfalab/core-components-button';
import { Plate } from '@alfalab/core-components-plate';
import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { Card, ErrorPlate, formatDateTime, Loading, Page } from '@smartcredit/shared';
import { useRegistrationDecision, useRegistrationPassport, useRegistrationRequests } from '../api';

export function RegistrationReviewPage() {
  const queue = useRegistrationRequests();
  const decision = useRegistrationDecision();
  const [selectedId, setSelectedId] = useState('');
  const [rejectionMessage, setRejectionMessage] = useState('');
  const items = queue.data ?? [];
  const selected = items.find((item) => item.id === selectedId) ?? items[0];

  useEffect(() => {
    if (selected && selected.id !== selectedId) setSelectedId(selected.id);
  }, [selected, selectedId]);
  useEffect(() => setRejectionMessage(''), [selected?.id]);

  const page2 = useRegistrationPassport(selected?.id ?? '', 2, Boolean(selected));
  const page3 = useRegistrationPassport(selected?.id ?? '', 3, Boolean(selected));
  const image2 = useObjectUrl(page2.data);
  const image3 = useObjectUrl(page3.data);

  const decide = async (approved: boolean) => {
    if (!selected) return;
    await decision.mutateAsync({ id: selected.id, approved, ...(approved ? {} : { rejectionMessage: rejectionMessage.trim() }) });
  };

  return (
    <Page title='Заявки на регистрацию' subtitle='Новые заявки доступны всем сотрудникам банка'>
      <div className='sc-registration-review'>
        <Card title={`Ожидают проверки · ${items.length}`}>
          {queue.isLoading && <Loading />}
          {queue.error && <ErrorPlate error={queue.error} />}
          {!queue.isLoading && !queue.error && items.length === 0 && <Plate view='positive' title='Очередь пуста'>Новых заявок на регистрацию нет.</Plate>}
          <div className='sc-registration-review__list'>
            {items.map((item) => (
              <button type='button' key={item.id} className={`sc-registration-review__item ${selected?.id === item.id ? 'is-active' : ''}`} onClick={() => setSelectedId(item.id)}>
                <strong>{item.applicantName}</strong>
                <span>{item.companyName}</span>
                <small>{item.inn} · {formatDateTime(item.submittedAt)}</small>
              </button>
            ))}
          </div>
        </Card>

        {selected && (
          <div className='sc-stack'>
            <Card title='Заявка на подключение'>
              <div className='sc-facts'>
                <Fact label='Заявитель'>{selected.applicantName}</Fact>
                <Fact label='Должность'>{selected.position}</Fact>
                <Fact label='Телефон'>{selected.phone}</Fact>
                <Fact label='Email'>{selected.email}</Fact>
                <Fact label='Компания'>{selected.companyName} · {selected.companyKind}</Fact>
                <Fact label='ИНН'>{selected.inn}</Fact>
                <Fact label='ОГРН / ОГРНИП'>{selected.ogrn}</Fact>
                <Fact label='Отправлена'>{formatDateTime(selected.submittedAt)}</Fact>
              </div>
            </Card>

            <Card title='Паспорт · разворот 2–3'>
              {page2.isLoading || page3.isLoading ? <Loading /> : null}
              {(page2.error || page3.error) && <ErrorPlate error={page2.error ?? page3.error} />}
              <div className='sc-registration-review__photos'>
                {image2 && <figure><img src={image2} alt='Вторая страница паспорта' /><figcaption>Страница 2</figcaption></figure>}
                {image3 && <figure><img src={image3} alt='Третья страница паспорта' /><figcaption>Страница 3</figcaption></figure>}
              </div>
            </Card>

            <Card title='Решение'>
              <label className='sc-registration-review__reason'>
                <span>Причина отказа — обязательна при отклонении</span>
                <textarea value={rejectionMessage} maxLength={500} rows={3} onChange={(event) => setRejectionMessage(event.currentTarget.value)} disabled={decision.isPending} />
              </label>
              {decision.error && <ErrorPlate error={decision.error} />}
              <div className='sc-row sc-registration-review__actions'>
                <Button view='accent' loading={decision.isPending} disabled={decision.isPending} onClick={() => void decide(true)}>Одобрить заявку</Button>
                <Button view='secondary' loading={decision.isPending} disabled={decision.isPending || rejectionMessage.trim().length < 5} onClick={() => void decide(false)}>Отклонить</Button>
              </div>
            </Card>
          </div>
        )}
      </div>
    </Page>
  );
}

function Fact({ label, children }: { label: string; children: ReactNode }) {
  return <div><div className='sc-muted'>{label}</div><div className='sc-strong'>{children}</div></div>;
}

function useObjectUrl(blob: Blob | undefined) {
  const url = useMemo(() => blob ? URL.createObjectURL(blob) : null, [blob]);
  useEffect(() => () => { if (url) URL.revokeObjectURL(url); }, [url]);
  return url;
}
