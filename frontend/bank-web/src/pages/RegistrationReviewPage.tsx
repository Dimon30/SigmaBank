import { Button } from '@alfalab/core-components-button';
import { Modal } from '@alfalab/core-components-modal';
import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { Link } from 'react-router';
import { Card, ErrorPlate, formatDateTime, formatMobilePhone, Loading, Page, useAuth, useFormDraft } from '@smartcredit/shared';
import { useRegistrationDecision, useRegistrationPassport, useRegistrationRequests } from '../api';

export function RegistrationReviewPage() {
  const { user } = useAuth();
  const queue = useRegistrationRequests();
  const decision = useRegistrationDecision();
  const { reset: resetDecision } = decision;
  const [selectedId, setSelectedId] = useState('');
  const [rejecting, setRejecting] = useState(false);
  const [preview, setPreview] = useState(false);
  const [approvedCompany, setApprovedCompany] = useState('');
  const items = queue.data ?? [];
  const selected = items.find((item) => item.id === selectedId) ?? items[0];

  const { values: { rejectionMessage }, setField, clear } = useFormDraft('registration-review:' + (selected?.id ?? 'none'), { rejectionMessage: '' });
  const setRejectionMessage = (value: string) => setField('rejectionMessage', value);

  useEffect(() => {
    if (selected && selected.id !== selectedId) setSelectedId(selected.id);
  }, [selected, selectedId]);
  useEffect(() => {
    setRejecting(false);
    setPreview(false);
    resetDecision();
  }, [selected?.id, resetDecision]);

  const page2 = useRegistrationPassport(selected?.id ?? '', 2, Boolean(selected));
  const page3 = useRegistrationPassport(selected?.id ?? '', 3, Boolean(selected?.hasSeparatePassportPages));
  const image2 = useObjectUrl(page2.data);
  const image3 = useObjectUrl(page3.data);
  const photoLoading = page2.isLoading || page3.isLoading;
  const photoError = page2.error ?? page3.error;

  const decide = async (approved: boolean) => {
    if (!selected || decision.isPending) return;
    setApprovedCompany('');
    try {
      await decision.mutateAsync({ id: selected.id, approved, ...(approved ? {} : { rejectionMessage: rejectionMessage.trim() }) });
      clear();
      if (approved) setApprovedCompany(selected.companyName);
    } catch {
      // The mutation error is displayed next to the decision controls.
    }
  };

  return (
    <div className='sc-registration-page'>
      <Page title='Проверка регистрации' subtitle='Сверьте данные представителя с паспортом и примите решение.'>
        <div role='status'>
          {approvedCompany && <Card title='Регистрация одобрена'>
            <p>Представитель {approvedCompany} может войти в кабинет.</p>
            {user?.role === 'HEAD' ? <>
              <p>Для доступа к очным черновикам агента проверьте право представителя действовать от имени компании.</p>
              <Link to='/company-authorities'>Перейти к проверке полномочий</Link>
            </> : <p>Для доступа к очным черновикам агента руководитель кредитования МСБ должен проверить полномочия представителя в разделе «Полномочия».</p>}
          </Card>}
        </div>
        {queue.isLoading && <Card><Loading /></Card>}
        {queue.error && <ErrorPlate error={queue.error} />}
        {!queue.isLoading && !queue.error && items.length === 0 && (
          <Card className='sc-registration-empty'>
            <span className='sc-registration-empty__icon' aria-hidden>✓</span>
            <h2>Все заявки проверены</h2>
            <p>Новые заявки появятся здесь автоматически.</p>
          </Card>
        )}
        {selected && (
          <div className='sc-registration-review'>
            <aside className='sc-registration-review__queue sc-card' aria-label='Очередь регистраций'>
              <div className='sc-registration-review__queue-head'><h2>Ожидают проверки</h2><span>{items.length}</span></div>
              <div className='sc-registration-review__list'>
                {items.map((item) => (
                  <button type='button' key={item.id} aria-pressed={selected.id === item.id} disabled={decision.isPending}
                    className={`sc-registration-review__item ${selected.id === item.id ? 'is-active' : ''}`} onClick={() => setSelectedId(item.id)}>
                    <strong>{item.companyName}</strong>
                    <span>{item.applicantName}</span>
                    <small>{item.inn} · {formatDateTime(item.submittedAt)}</small>
                  </button>
                ))}
              </div>
            </aside>

            <section className='sc-registration-review__workspace sc-card' aria-label='Проверка выбранной заявки'>
              <header className='sc-registration-review__head'>
                <div><span className='sc-registration-review__eyebrow'>Представитель компании</span><h2>{selected.applicantName}</h2></div>
                <span className='sc-registration-review__status'>На проверке</span>
              </header>
              <div className='sc-registration-review__body'>
                <section className='sc-registration-review__passport' aria-label='Фото паспорта'>
                  <div className='sc-registration-review__passport-head'>
                    <div><h3>Паспорт</h3><span>Разворот · страницы 2–3</span></div>
                    <Button view='secondary' size={32} disabled={!image2} onClick={() => setPreview(true)}>Увеличить фото</Button>
                  </div>
                  <div className='sc-registration-review__viewer'>
                    {photoLoading && <Loading text='Загружаем паспорт…' />}
                    {photoError && <ErrorPlate error={photoError} title='Не удалось загрузить фото' />}
                    {!photoLoading && !photoError && (
                      <div className='sc-registration-review__photos'>
                        {image2 && <figure><img src={image2} alt={selected.hasSeparatePassportPages ? 'Вторая страница паспорта' : 'Разворот паспорта — страницы 2 и 3'} />{selected.hasSeparatePassportPages && <figcaption>Страница 2</figcaption>}</figure>}
                        {image3 && <figure><img src={image3} alt='Третья страница паспорта' /><figcaption>Страница 3</figcaption></figure>}
                      </div>
                    )}
                  </div>
                </section>

                <div className='sc-registration-review__inspector'>
                  <div className='sc-registration-review__inspector-data'>
                  <section className='sc-registration-review__details'>
                    <h3>Данные представителя</h3>
                    <dl>
                      <Fact label='Должность'>{selected.position}</Fact>
                      <Fact label='Мобильный телефон'>{formatMobilePhone(selected.phone)}</Fact>
                      <Fact label='Email'>{selected.email}</Fact>
                    </dl>
                  </section>
                  <section className='sc-registration-review__details'>
                    <h3>Компания</h3>
                    <p className='sc-registration-review__company'>{selected.companyName}<small>{selected.companyKind}</small></p>
                    <dl className='sc-registration-review__requisites'>
                      <Fact label='ИНН'>{selected.inn}</Fact>
                      <Fact label={selected.companyKind === 'Юридическое лицо' ? 'ОГРН' : 'ОГРНИП'}>{selected.ogrn}</Fact>
                    </dl>
                  </section>
                  </div>
                  <section className='sc-registration-review__decision' aria-label='Решение по регистрации'>
                    {decision.error && <ErrorPlate error={decision.error} />}
                    {rejecting ? (
                      <form onSubmit={(event) => { event.preventDefault(); void decide(false); }}>
                        <label className='sc-registration-review__reason'>
                          <span>Причина отказа</span>
                          <textarea autoFocus placeholder='Что нужно исправить заявителю' value={rejectionMessage} minLength={5} maxLength={500} rows={3} required onChange={(event) => setRejectionMessage(event.currentTarget.value)} disabled={decision.isPending} />
                          <small>От 5 до 500 символов. Причину увидит заявитель.</small>
                        </label>
                        <Button type='submit' view='accent' block loading={decision.isPending} disabled={decision.isPending || rejectionMessage.trim().length < 5}>Подтвердить отказ</Button>
                        <Button view='text' block disabled={decision.isPending} onClick={() => setRejecting(false)}>Отмена</Button>
                      </form>
                    ) : (
                      <>
                        <p>Паспорт и данные совпадают?</p>
                        <Button view='accent' size={48} block loading={decision.isPending} disabled={decision.isPending || photoLoading || Boolean(photoError)} onClick={() => void decide(true)}>Одобрить заявку</Button>
                        <Button view='secondary' size={48} block disabled={decision.isPending} onClick={() => setRejecting(true)}>Отклонить</Button>
                      </>
                    )}
                  </section>
                </div>
              </div>
              <footer className='sc-registration-review__foot'>Подана {formatDateTime(selected.submittedAt)}</footer>
            </section>
          </div>
        )}
        <Modal open={preview && Boolean(selected)} onClose={() => setPreview(false)} size={1140} hasCloser>
          <Modal.Header title='Паспорт · страницы 2–3' />
          <Modal.Content>
            <div className='sc-registration-review__preview'>
              {image2 && <img src={image2} alt={selected?.hasSeparatePassportPages ? 'Вторая страница паспорта' : 'Разворот паспорта — страницы 2 и 3'} />}
              {image3 && <img src={image3} alt='Третья страница паспорта' />}
            </div>
          </Modal.Content>
        </Modal>
      </Page>
    </div>
  );
}

function Fact({ label, children }: { label: string; children: ReactNode }) {
  return <div><dt>{label}</dt><dd>{children}</dd></div>;
}

function useObjectUrl(blob: Blob | undefined) {
  const url = useMemo(() => blob ? URL.createObjectURL(blob) : null, [blob]);
  useEffect(() => () => { if (url) URL.revokeObjectURL(url); }, [url]);
  return url;
}
