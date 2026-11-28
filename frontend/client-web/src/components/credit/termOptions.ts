/** Показываем также текущее значение: распознанный или сохранённый срок не заменяется ближайшим. */
export function selectableTerms(suggested: number[], selected: number | null | undefined): number[] {
  const available = [...new Set(suggested.filter((term) => Number.isSafeInteger(term) && term > 0))];
  if (selected != null && Number.isSafeInteger(selected) && selected > 0 && !available.includes(selected)) available.push(selected);
  return available.sort((a, b) => a - b);
}
