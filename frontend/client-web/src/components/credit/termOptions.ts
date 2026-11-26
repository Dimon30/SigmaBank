/** Показываем также текущее значение: распознанный или сохранённый срок не заменяется ближайшим. */
export function selectableTerms(suggested: number[], selected: number | null | undefined): number[] {
  return selected != null && !suggested.includes(selected) ? [...suggested, selected].sort((a, b) => a - b) : suggested;
}
