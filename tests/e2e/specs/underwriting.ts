import { expect, type Page } from '@playwright/test';

export async function openDecisionForm(page: Page) {
  const claim = page.getByRole('button', { name: 'Взять в работу', exact: true });
  const decide = page.getByRole('button', { name: 'Принять решение', exact: true });
  await expect(claim.or(decide).first()).toBeVisible();
  if (!await decide.isVisible()) await claim.click();
  await expect(decide).toBeEnabled();
}
