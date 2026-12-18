# complead Java examples

A small bank API written with Spring Boot 4 (Java 25) that shows how a backend uses the complead Java SDKs:

1. **Screen** a new customer's name and register the customer (`/customers`).
2. **Send a transaction** for monitoring and act on its decision (`/transfers`).
3. **Send Signals server events** for sign-up, login and logout (`/customers`, `/login`, `/logout`).

Customers, sessions and transfers are kept in memory. The login is a stand-in for your own authentication.
The same HTTP contract is implemented in the .NET, Node.js and Python example repositories, so the web and Android
Signals examples work with any of them.

> The complead API SDKs are in preview (`0.1.0-preview.7`). Class and method names can still change.

## Prerequisites

- JDK 25
- An API user with OAuth client credentials (General Settings > API & Development)
- The `source` and `channel` ids of your organization (`General/Transaction/Metadata`) and the key of the rule set to run

## Run

```
export COMPLEAD_CLIENT_ID=<your-client-id>
export COMPLEAD_CLIENT_SECRET=<your-client-secret>
export COMPLEAD_RULE_SET_KEY=<your-rule-set-key>
export COMPLEAD_TRANSACTION_SOURCE=<source-id>
export COMPLEAD_TRANSACTION_CHANNEL=<channel-id>
./gradlew bootRun
```

Build and test: `./gradlew build`. The tests replace the SDK classes with mocks; nothing calls complead.

### complead settings

| Variable | Used for |
|---|---|
| `COMPLEAD_CLIENT_ID`, `COMPLEAD_CLIENT_SECRET` | OAuth client credentials of the API user |
| `COMPLEAD_RULE_SET_KEY` | `triggeredRuleSetKey` of the transactions |
| `COMPLEAD_TRANSACTION_SOURCE`, `COMPLEAD_TRANSACTION_CHANNEL` | The organization's `source` and `channel` ids |
| `COMPLEAD_API_BASE_URL` | Optional, default `https://api.complead.ai`; for the sandbox, the API host complead support sends you with your sandbox API user |
| `COMPLEAD_SIGNALS_BASE_URL` | Optional, default `https://signals.complead.ai`, EU `https://signals-eu.complead.ai`, sandbox `https://sandbox-signals.complead.ai` |

The application stops at startup and names the variable when a required one is missing.

### Bank settings

| Variable | Used for |
|---|---|
| `PORT` | Port to listen on, default `5000` |
| `BANK_ALLOWED_ORIGIN` | Browser origin allowed by CORS, default `http://localhost:5173` (methods GET and POST; headers `Content-Type`, `Authorization`, `X-Session-Id`) |

Signals events carry the caller's IP address. Behind a proxy or load balancer, set `server.forward-headers-strategy`
(for example `server.forward-headers-strategy=native`) so the remote address is the customer's, not the proxy's.
An IPv4-mapped IPv6 address (`::ffff:1.2.3.4`) is sent as `1.2.3.4`.

## Endpoints

| Method and path | Request | Success | Errors |
|---|---|---|---|
| `POST /customers` | JSON `fullName`, `username`, `password`, optional `birthDate` (`yyyy-MM-dd`), `nationality` (ISO 3166-1 alpha-2); header `X-Session-Id` | `201` `customerNumber`, `status` (`active` or `in_review`), `screeningReference`, `riskLevelId` | `409 username_taken`; complead 400 gives `422` with complead's `errorCode`; complead unreachable gives `503 complead_unavailable` |
| `POST /login` | JSON `username`, `password`; header `X-Session-Id` | `200` `token`, `customerNumber` | `401 invalid_credentials` |
| `POST /logout` | `Authorization: Bearer <token>`; header `X-Session-Id` | `204` | `401` |
| `POST /transfers` | `Authorization: Bearer <token>`; header `X-Session-Id`; JSON `toIban`, `toName`, `amount`, `currency` (for example `TRY`) | `200` `transferId`, `status` (`approved`, `in_review`, `held`, `blocked`), `triggeredAlarm`, `totalScore` | `401`; `422` and `503` as above |

A request without `X-Session-Id` still works; only its Signals event is skipped.

## The flows

| Flow | File | complead calls |
|---|---|---|
| Onboarding | [`Onboarding.java`](src/main/java/ai/complead/examples/bank/Onboarding.java) | `ScanApi.scanName` (name screening), `CustomerApi.create` / `get` (customer risk assessment). Any screening match stores the customer as `in_review`. |
| Transfer | [`Transfers.java`](src/main/java/ai/complead/examples/bank/Transfers.java) | `TransactionApi.create` / `get`. Maps the decision: Approve, Review, Hold, Block to `approved`, `in_review`, `held`, `blocked`. |
| Signals events | [`SignalsEvents.java`](src/main/java/ai/complead/examples/bank/SignalsEvents.java) | `SignalsApi.sendServerEvent` (`account_created`, `login_success`, `login_failed`, `logout`). |
| SDK setup | [`BankApplication.java`](src/main/java/ai/complead/examples/bank/BankApplication.java) | One `ApiClient` per package: base URI, then credentials, then the API class. |

Things the code does on purpose:

- **No blind retry.** A timeout of `Customer_Create` or `Transaction_Create` does not say whether complead stored the
  record. The backend reads it first (`Customer_Get`, `Transaction_Get` with the transfer id, using `firstDecision`)
  and sends it again only when it is not found (404, or `TXN1009` for a transaction). Screening is never repeated.
- **Business errors are not retried.** A 400 is returned as `422` with complead's `errorCode`; a 400 without a JSON
  error body is `422 rejected`; any other failure (including a gateway's HTML page) is `503 complead_unavailable`.
- **Signals never blocks the request.** The Signals call waits at most 2 seconds; a failure or timeout is logged and
  the login or transfer answers as usual.
- The Signals client gets its token from `COMPLEAD_API_BASE_URL` (`/oauth/token`), so a sandbox setup needs only the two
  base URLs.

## Documentation

- [SDKs](https://docs.complead.ai/sdks/)
- [Create a customer](https://docs.complead.ai/create-a-customer/)
- [Check a transaction](https://docs.complead.ai/check-a-transaction/)
- [Signals for the backend](https://docs.complead.ai/signals-backend/)

## Other examples

- [complead-dotnet-examples](https://github.com/compleadai/complead-dotnet-examples)
- [complead-node-examples](https://github.com/compleadai/complead-node-examples)
- [complead-java-examples](https://github.com/compleadai/complead-java-examples)
- [complead-python-examples](https://github.com/compleadai/complead-python-examples)
- [complead-signals-web-examples](https://github.com/compleadai/complead-signals-web-examples)
- [complead-signals-android-examples](https://github.com/compleadai/complead-signals-android-examples)

## License

Apache-2.0, see [LICENSE](LICENSE).
