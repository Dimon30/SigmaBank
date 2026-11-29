import { Button } from '@alfalab/core-components-button';
import { Textarea } from '@alfalab/core-components-textarea';
import { useFormDraft } from '@smartcredit/shared';

const limit = 1000;
type Clarification = { prompt: string; original: string; revise: boolean };

export function ProposalForm({ id, busy, saving, request, clear, close }: {
  id: string;
  busy: boolean; saving: boolean;
  request: (task: string) => Promise<{ question: string | null }>;
  clear: () => void; close: () => void;
}) {
  const { values: form, setField, setValues } = useFormDraft('assistant:' + id, {
    text: '', reply: '', prompt: '', original: '', revise: false,
  });
  const { text, reply } = form;
  const question: Clarification | null = form.prompt ? { prompt: form.prompt, original: form.original, revise: form.revise } : null;
  const setText = (value: string) => setField('text', value);
  const setReply = (value: string) => setField('reply', value);
  const setQuestion = (value: Clarification | null) => setValues(previous => ({ ...previous,
    prompt: value?.prompt ?? '', original: value?.original ?? '', revise: value?.revise ?? false,
  }));
  const taskLabel = question?.revise ? 'Уточнённая задача' : 'Задача бизнеса';
  const answering = !!question && !question.revise;
  const task = answering ? [text.trim(), reply.trim()].join('. ') : text.trim();
  const tooLong = task.length > limit;
  const submit = async () => {
    try {
      const result = await request(task);
      setText(task);
      setReply('');
      setQuestion(result.question ? {
        prompt: result.question, original: question?.original ?? task,
        revise: result.question === question?.prompt,
      } : null);
    } catch {
      // Ошибка запроса выводится рядом с формой. Задача и ответ сохраняются для повтора.
    }
  };
  const changeText = (value: string) => { setText(value); clear(); };
  return <>
    {question && <div role='status'><strong>{question.prompt}</strong></div>}
    {question?.revise && <>
      <details><summary>Исходная задача</summary><p>{question.original}</p></details>
      <p>Замените спорные значения в тексте. Оставьте точные сумму, срок и цель кредита, которые вы хотите указать.</p>
    </>}
    <Textarea label={taskLabel} aria-label={taskLabel}
      value={text} block maxLength={limit} readOnly={answering} disabled={busy}
      placeholder='Нужно 2 млн рублей на оборудование на 24 месяца'
      onChange={(_, { value }) => changeText(value)} />
    {answering && <Textarea aria-label='Ответ на уточнение' label='Ответ на уточнение' value={reply} block maxLength={limit} disabled={busy}
      placeholder='Например, «Срок кредита — 24 месяца»'
      onChange={(_, { value }) => setReply(value)} />}
    {tooLong && <p role='alert' className='sc-error-message'>Сократите уточнённую задачу до 1000 символов.</p>}
    <div className='sc-row'>
      <Button view='secondary' loading={busy && !saving}
        disabled={busy || tooLong || task.length < 3 || (answering && !reply.trim())}
        onClick={() => void submit()}>{question ? 'Проверить уточнение' : 'Предложить правки'}</Button>
      {answering && <Button view='text' disabled={busy} onClick={() => {
        if (reply.trim()) setText(task);
        setQuestion({ ...question, revise: true });
      }}>Исправить исходный текст</Button>}
      <Button view='text' disabled={saving} onClick={close}>Закрыть</Button>
    </div>
  </>;
}
