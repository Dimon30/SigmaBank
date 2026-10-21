/** Откуда ответ помощника: модель или шаблон. Ответы ИИ всегда помечены — решения он не принимает. */
export function AiNote({ source, model, role }: { source: 'AI' | 'TEMPLATE'; model?: string | null; role: 'client' | 'bank' }) {
  return source === 'AI' ? (
    <span className='sc-ai-note sc-ai-note--ai' title='Ответ сформирован языковой моделью с открытыми весами, работающей локально'>
      Ответ ИИ{model ? ` · ${model}` : ''} · {role === 'bank' ? 'по фактам досье, решение принимает специалист' : 'проверяйте цифры в условиях'}
    </span>
  ) : (
    <span className='sc-ai-note'>Сформировано по шаблону из данных заявки</span>
  );
}
