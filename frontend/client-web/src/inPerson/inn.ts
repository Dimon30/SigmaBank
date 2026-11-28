const companyWeights = [2, 4, 10, 3, 5, 9, 4, 6, 8];
const entrepreneurFirstWeights = [7, 2, 4, 10, 3, 5, 9, 4, 6, 8];
const entrepreneurLastWeights = [3, 7, 2, 4, 10, 3, 5, 9, 4, 6, 8];

function matchesCheckDigit(inn: string, weights: number[]) {
  const sum = weights.reduce((total, weight, position) => total + Number(inn[position]) * weight, 0);
  return (sum % 11) % 10 === Number(inn[weights.length]);
}

// Соответствует серверной проверке TaxpayerId перед созданием очного черновика.
export function validBusinessInn(inn: string) {
  if (!/^(?:\d{10}|\d{12})$/.test(inn) || inn.startsWith('00')) return false;
  if (inn.length === 10) return matchesCheckDigit(inn, companyWeights);
  return matchesCheckDigit(inn, entrepreneurFirstWeights) && matchesCheckDigit(inn, entrepreneurLastWeights);
}
