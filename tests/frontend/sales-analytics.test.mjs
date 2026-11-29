import test from 'node:test';
import assert from 'node:assert/strict';
import { matchesDealFilter, summarizeReferrals } from '../../frontend/client-web/src/referrals/analytics.ts';

const referral = (stage, rewardStatus = 'PENDING', rewardRub = null) => ({ stage, rewardStatus, rewardRub, orderPaid: false });

test('earnings include only accrued commission, with kopecks; cancelled and expected rewards are excluded', () => {
  const result = summarizeReferrals([
    referral('SIGNED', 'ACCRUED', 100000), referral('ISSUED', 'ACCRUED', 1234.56),
    referral('ISSUED', 'ACCRUED', 0.1), referral('SIGNED', 'ACCRUED', 0.2),
    referral('APPROVED', 'PENDING', 90000), referral('CLOSED', 'CANCELLED', 50000),
  ]);
  assert.equal(result.accruedRub, 101234.86);
  assert.equal(result.accrued.length, 4);
  assert.equal(result.averageRewardRub, 101234.86 / 4);
  assert.equal(result.contracts, 4);
  assert.equal(result.conversion, 4 / 6);
});

test('distribution accounts for every stage once and active applications exclude unused invitations and finished deals', () => {
  const items = ['INVITED', 'EXPIRED', 'DRAFT', 'IN_PROGRESS', 'ACTION_REQUIRED', 'APPROVED', 'SIGNED', 'ISSUED', 'CLOSED'].map((stage) => referral(stage));
  const result = summarizeReferrals(items);
  assert.equal(result.active, 4);
  assert.equal(result.actionRequired, 1);
  assert.deepEqual(result.distribution.map((group) => group.count), [1, 1, 2, 1, 2, 0, 2]);
  assert.equal(result.distribution.reduce((sum, group) => sum + group.count, 0), items.length);
  assert.equal(items.filter((item) => matchesDealFilter(item, 'ACTIVE')).length, 4);
  assert.equal(items.filter((item) => matchesDealFilter(item, 'CLOSED')).length, 4);
  assert.equal(items.filter((item) => matchesDealFilter(item, 'ACTION_REQUIRED')).length, 1);
  assert.equal(matchesDealFilter(referral('SIGNED', 'ACCRUED', 10), 'ACCRUED'), true);
  assert.equal(matchesDealFilter(undefined, 'ALL'), true);
  assert.equal(matchesDealFilter(undefined, 'ACCRUED'), false);
});

test('paid orders count independently of credit, including expired links and previously financed purchases', () => {
  const paid = (item) => ({ ...item, orderPaid: true });
  const items = [
    paid(referral('INVITED')), paid(referral('EXPIRED', 'CANCELLED')), paid(referral('ISSUED', 'ACCRUED', 50)),
    paid(referral('DRAFT')), referral('INVITED'), referral('EXPIRED'), referral('DRAFT'),
  ];
  const result = summarizeReferrals(items);
  assert.equal(result.paidOrders, 4);
  assert.equal(result.contracts, 1);
  assert.equal(result.accruedRub, 50);
  assert.equal(result.active, 2);
  assert.deepEqual(result.distribution.map((group) => group.count), [1, 2, 0, 0, 1, 2, 1]);
  assert.deepEqual(items.filter((item) => matchesDealFilter(item, 'PAID')), items.slice(0, 4));
  assert.equal(matchesDealFilter(items[0], 'CLOSED'), true);
  assert.equal(matchesDealFilter(items[3], 'CLOSED'), false);
  assert.equal(matchesDealFilter(undefined, 'PAID'), false);
});

test('empty portfolio and missing commission amounts do not invent a conversion or average', () => {
  const empty = summarizeReferrals([]);
  assert.equal(empty.accruedRub, 0);
  assert.equal(empty.paidOrders, 0);
  assert.equal(empty.conversion, null);
  assert.equal(empty.averageRewardRub, null);
  const unknown = summarizeReferrals([referral('SIGNED', 'ACCRUED')]);
  assert.equal(unknown.amountsComplete, false);
  assert.equal(unknown.averageRewardRub, null);
});
