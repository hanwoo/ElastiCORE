import assert from 'node:assert/strict';
import { test } from 'node:test';

import { PaymentMethod, PaymentMethodColumns, PaymentMethodLabel, paymentMethodOf } from '../PaymentMethod';

/**
 * An enumeration's other columns (issue 397): what the Kotlin enum holds as
 * properties, the screen reads from PaymentMethodColumns by the value a DTO
 * carries - not from a copy of its own.
 */

test('a column is read by the wire value', () => {
    const method = paymentMethodOf('CA');
    assert.equal(method, PaymentMethod.CASH);
    assert.deepEqual(PaymentMethodColumns[method!], { online: false, feePercent: 0 });
    assert.equal(PaymentMethodColumns[PaymentMethod.PAYPAL].feePercent, 4);
});

test('the code and the label are not columns', () => {
    assert.deepEqual(Object.keys(PaymentMethodColumns[PaymentMethod.CREDIT_CARD]), ['online', 'feePercent']);
    assert.equal(PaymentMethodLabel[PaymentMethod.CREDIT_CARD], 'Credit Card');
});

test('every value has its columns', () => {
    const online = Object.values(PaymentMethod).filter((m) => PaymentMethodColumns[m].online);
    assert.deepEqual(online, ['CC', 'DC', 'BT', 'PP']);
});
