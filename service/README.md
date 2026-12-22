# The license service of Ratchet IDE

One Cloudflare Worker, `worker.mjs`. **It isn't deployed yet.**

It exists because somebody has to sign license keys with a private key that isn't in the open source, after asking Stripe whether a
subscription is paid. GitHub Pages can't run code. It has no database: Stripe knows who has paid.

| Address | Who calls it | What it does |
|---|---|---|
| `GET /license?session_id=…` | Stripe, after a payment | Shows the license key, for 2 days |
| `POST /license/renew` | The IDE, in the last 20 days of a key | Gives a key with a later end if the subscription is active |

A key ends 14 days after the paid period, so a canceled subscription ends without a list of blocked keys. It has the ID of the subscription, the
plan and the end, and no name or email address.

## Test

```shell
node --test service/worker.test.mjs   # the service, with a stand-in for Stripe
ide/test/test.sh          # the IDE reads the keys of the service. Needs the IDE's sources
```

## Deploy

1. `node service/new-key.mjs <file outside of the repository>` makes the pair of keys. **Keep a safe copy of the private one.** Without it,
   every key and every IDE has to be replaced.
2. Create the Worker with these values. Use a sandbox of Stripe and another pair of keys for tests.

   | Name | Value |
   |---|---|
   | `STRIPE_KEY`, secret | A restricted key that can only read Checkout Sessions and Subscriptions |
   | `LICENSE_PRIVATE_KEY`, secret | From step 1 |
   | `LICENSE_PUBLIC_KEY` | From step 1 |
   | `PRICES` | `price_1UpR1mKreBQXYrvDIm00sGEa=monthly price_1UpRT0KreBQXYrvDt2rGqXbM=yearly` |

3. Limit the requests from each address in Cloudflare.
4. Put the public key and the service's address into `ide/product/customization/resources/ratchet-ide.properties`.
5. Let the payment links lead to `/license?session_id={CHECKOUT_SESSION_ID}` after a payment.
