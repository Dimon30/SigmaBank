/** Transport shape used by the deployed API, including the asynchronous variant. */
export function application(body) {
  const details = body?.details;
  if (!details?.identity || !details.lifecycle || !details.form) return null;
  const identity = details.identity;
  if (typeof identity.id !== 'string' || typeof identity.status !== 'string') return null;
  if (!Number.isInteger(details.lifecycle.version)) return null;
  return { id: identity.id, status: identity.status, version: details.lifecycle.version };
}

export function finalStatus(status) {
  return ['APPROVED', 'COUNTER_OFFER', 'REJECTED', 'MANUAL_REVIEW', 'INFO_REQUESTED'].includes(status);
}
