# Developing the plugin

What the code and the [README](../README.md) don't say by themselves, for whoever changes the plugin next, people and
coding agents alike. The README has the features, the build commands and the release workflows. Correct this file in the
same commit as what it describes.

## How it works

Rattle (`.rt`) and AnTT (`.antt`) are two languages with one set of PSI classes, in `src/main/kotlin/com/jonnyzzz/rattle`:

| Where | What |
|---|---|
| `RattleLexer`, `RattleParser` | Rattle. The braces of a clause, such as `ensures { .. }`, hold tokens of `AnttTokens`, and `AnttParsing` parses them. |
| `antt/AnttLexer`, `antt/AnttParser` | AnTT, whose declarations follow from the layout of lines |
| `antt/AnttDeclarations` | Lists a file's AnTT declarations from its text alone, for the index |
| `psi/Psi.kt` | `NamedElement` for all that has a name, `Kind` for what it is, `ReferenceElement` for each mention |
| `psi/Index.kt` | `DeclarationIndex`: where each name is declared. `LibraryIndex`: crates from `BUILD.bazel`, AnTT libraries from `antt-project.json` |
| `psi/Modules.kt`, `psi/Types.kt`, `psi/RattleReference.kt` | What a name in Rattle means: modules and imports, simple types, then the rest |
| `psi/Members.kt` | All that a type or a module has, for completion. Where the type isn't known, completion offers the crate's members. It can't tell which types an `impl<T> A for T` is for, so the methods of the crate's traits come last |
| `psi/AnttReference.kt` | What a name in AnTT means, also in a clause |
| `psi/Crates.kt` | A crate's folder, and the names that Rattle's build generates: `expr-impl-UnOp-eval` is `eval` of `impl UnOp` in `src/expr.rt`. The links between code and proofs rest on these. |
| `run/` | The commands behind the icons in the gutter. `Commands` picks them, by the text of `BUILD.bazel` |
| `features/`, `Editing.kt`, `Indents.kt` | The IDE's features, registered in `plugin.xml` |

## What must stay true

- **The parsers leave types, expressions and terms as flat runs** of names and brackets. So don't expect a tree of an
  expression in the PSI: `Types` reads backwards from a `.` instead, and `Expressions` decides from the operators whether some
  neighbours are a whole expression. It refuses what it isn't sure of.
- **Resolving a name must not parse unrelated files.** Rattle has some 500 MB of proofs. Ask `DeclarationIndex` first,
  choose among its `Place`s, and only then call `element()`. `FeaturesTest.testOnlyTheTargetIsParsed` checks it.
- **`AnttDeclarations` must find all that `AnttParser` declares**, at the same offsets. Change both together.
  `SourcesParserTest` compares them.
- **Raise `getVersion()` of an index when what it stores changes.** For `DeclarationIndex` that includes `RattleParser`,
  `AnttDeclarations`, `Crate.pathInFile`, and the order of `Kind`, which is stored by its ordinal.
- **Lookahead and recursion have limits** (`MAX_AHEAD`, `MAX_DEPTH`), and long scans call `ProgressManager.checkCanceled()`.
  Without them, broken code hangs the editor.
- **`UsageCounts` runs for each declaration of an open file**, so it leaves out names that are in too many files, and operators, which would mean reading
  every file. AnTT's names may be in more files than Rattle's, since following them needs no types. It says nothing instead of "no usages", because some uses can't be followed.
- **Code from others is named in `NOTICE.md`**, with its license, and at the top of the file that has it. The plugin's ZIP includes `NOTICE.md`.
- **References are soft**, and a name that is too ambiguous leads nowhere (`MAX_CHOICES`) rather than to a guess.
- **Rattle's `library/std` has links to files in `library/third_party`.** Each of these files must count once.
- **Only `com.intellij.modules.platform` is a dependency**, so that the plugin loads in every IDE. Use no internal API.
- **`usage/Usage.kt` sends nothing without an explicit yes, and nothing while no Rattle or AnTT file is in use.** JetBrains Marketplace's
  approval guidelines, 2.2(d) and (e), demand both. `UsageTest` has the names of all values that it sends: the privacy policy lists the same, so
  change the policy first. PostHog's project token is in the source on purpose: it can only send events.
- **The plugin's name and ID are both in `build.gradle.kts` and in `plugin.xml`**, and the build's win. The ID
  `com.jonnyzzz.rattle` can't change any more, since it has been uploaded to Marketplace. The name must not have
  "IntelliJ", "IDEA", "JetBrains" or "Plugin" in it (`PluginNameTest`).

## Tests

Write the test first, and see it fail. Where to add one:

| For | Test |
|---|---|
| Following a name through modules, crates and types | `ResolveTest`: a small project, where `<use>` has to lead to `<def>` and nothing else |
| Rare but valid code | `EdgeCasesTest`, with the same markers. Without a `<def>`, the name has to lead nowhere |
| Unfinished or damaged code, and hangs | `BrokenInputTest` |
| Typing, pasting, undo, and edits while indexing | `EditingTest` |
| Renaming a module with its file | `RenameModuleTest`, `RenameAnttModuleTest`, and `RenameModuleUndoTest` on a real disk, which undo needs |
| Completion after `.` and `::` | `TypedCompletionTest`, and `SourcesResolveTest` for how often it is right in Rattle's sources |
| The theorems of the gift cards, `website/proofs` | `GiftsTest`, which also writes the colors that the page shows |
| Reformat Code | `FormatTest`, with scripts in place of the formatters |
| Running something from the gutter | `RunTest` |
| Deleting a declaration | `SafeDeleteTest` |
| Introducing a variable | `IntroduceVariableTest` |
| What the editor shows above a declaration | `UsageCountsTest` |
| Time that grows faster than the file | `PerformanceTest`, which compares two sizes and not seconds |
| Rattle's own examples | `ExamplesTest`, on the unmodified copies in `src/test/testData/rattle` |

After a change to a lexer, a parser, an index or resolving, also run what the **Rattle sources** workflow runs. It needs a
checkout of [Rattle](https://github.com/anthropics/rattle):

```shell
./gradlew test --tests '*Sources*' -PrattleSources=../rattle
```

At Rattle's commit `3237c14`, this gives:

- 38,097 files parsed, 6 of them with problems. Those that the test accepts are in Rattle's `tests/errors`, or are
  `.core.antt` files.
- 1,883 files in Rattle's `tests`, 2 of them with syntax errors, both on purpose.
- 95.2% of the names in the `.rt` files there lead to a declaration, and 87.4% in `.antt`, leaving out built-in words and
  `tests/errors`. The test fails below 94% and 86%. Raise these limits when resolving gets better, and don't lower them to
  make a change pass.

The rest are mostly names that macros or Rattle's build generate, and methods that need real type inference.

## Changing versions

- **An IDE to verify against** is in three places that must agree: `verifiedIdes` in `build.gradle.kts`, the matrix in
  `build.yml`, and the README's table.
- **Rattle's commit** is `RATTLE_COMMIT` in `rattle.yml`. The examples in `src/test/testData/rattle` are from the same one,
  and their README names it.
- **The Plugin Verifier** has a fixed version in `build.gradle.kts`. Without one, each build asks every repository for the newest, even with
  a full cache, and fails if one refuses. Raise it at times, with its checksum: newer versions know newer IDEs.
- **Checksums:** the README says how to add them. `--write-verification-metadata` on one system misses the JetBrains Runtime
  and Android Studio of the others, and the build then fails there, such as in CI on Linux.
- Use no snapshot versions, and pin actions by commit.

## Releasing

- **After a change to a workflow or the build, rehearse:** `git push origin main:release-check`, and delete the branch
  after the run.
- **Don't push workflow changes to `main` while a release or a rehearsal runs.** GitHub then refuses to create the release.
  A new run uses the same version.
- **`RELEASE_NOTES.md` has to start with the next version**, or the release stops at once. Update `change-notes` in `plugin.xml` with it.
- **A published release can't be corrected**, since releases are immutable. A fix needs the next version.
- A push to `main` cancels the checks of the commit before it.

## Website

https://ratchet-ide.dev is one static page, in `website/`. `website/build.sh` puts it into `build/website`, along with the
plugin's icon and `docs/screenshots`, and fails if a local link leads nowhere. Open `build/website/index.html` to see it.

- **Deploy with `git push origin main:website`**, once `main` has the commit. The branch `website` holds no built files, and the
  workflow refuses commits that aren't in `main`.
- **Don't have a workflow commit the built site to a branch instead.** A push with `GITHUB_TOKEN` doesn't start a Pages build.
- **The domain is set in Settings | Pages**, and not in a `CNAME` file, which GitHub ignores when a workflow deploys.
- **The page repeats what the README says** about features, limits, installing and supported IDEs. Change both together.
- **It loads nothing from other sites** and stores nothing in the browser. Its only script, `analytics.js`, counts page views and new gift cards (`gift_card_created`, with the theorem and never the names) with PostHog, without cookies. PostHog's
  own script is a copy with a fixed checksum, from `website/build.sh`. The PostHog project needs "Cookieless tracking" on, or it drops these events. Before you send more, change `privacy.html`.
- **The gift cards are `gift.html`**, and a page for each theorem, such as `gift-next-year.html`. The names are behind the `#`, in the code of `gift-link.js`, which `node --test website/gift-link.test.mjs` tests. The code isn't a secret and proves nothing. `website/gifts.py` makes those from the files in
  `website/proofs/src`, one for each theorem. [Their README](../website/proofs/README.md) says how to add one, and what to do after merging it.
- **The pictures on the cards are drawn in `gift-scenes.js` and moved by `gift.css`.** After a change, draw the ones for messengers again: `website/build.sh`, then `python3 website/gifts.py --pictures`.
  A link's picture says "For you" and not the name: the messenger's server fetches it, and the name never gets to a server.
- **The names on a card must not leave the browser.** They are only behind the `#`, and `analytics.js` takes that off the addresses that it sends. Keep that.
- **"Share it" and "Instagram" share a picture of the card**, which `gift.js` draws in the browser from `website/cards`, with the names above it. The link is in the message and in the clipboard. Instagram has no address for sharing,
  so its button opens the phone's list of apps, or saves the picture on a computer. An iPhone shows an empty icon in that list for every picture from a website (seen on iOS 27.3), so the page shows the picture above it.
- **`favicon.ico` and `apple-touch-icon.png` are drawn from the plugin's icon.** Draw them again if it changes.
- **The page says that AnTT has checked each proof.** The workflow "Gift proofs" does it, so merge no theorem before it is green.
- **"Treat me to a coffee" on the gift cards** ("Buy Me a Coffee" is a company's name) comes after a card is copied or shared, and once more when people are back from the other app. A received card has it from the start, also before it is opened: next to the closed card, the page says what this is. On a phone that is above the card, and the buttons stay at the foot of the screen. It leads to the payment link of Stripe in `SUPPORT` in `gift.js`, where the customer chooses the amount. An empty `SUPPORT` hides all of it.
  It is for the author's work, and must not look like a price for the plugin.
- **The standalone IDE is called Ratchet IDE**, without "Rattle", which is Anthropic's. The plugin stays "Rattle and AnTT", and
  the page must keep saying that both are unofficial.
- **The prices are for Ratchet IDE, and never for the plugin.** JetBrains Marketplace's Developer Agreement, 4.4, forbids any fees for a
  free plugin. Keep prices, and links to them, out of the plugin, its description, its Marketplace page and the README.
  The README's top has one button, "Treat me to a coffee", like the one on jonnyzzz.com/support, for the author's work: the author asked for it (2026-12-23). It buys nothing, and stays out of the other places.
- **The terms and the privacy policy are pages of the website:** `terms.html` and `privacy.html`. The IDE links to them. If a change of the terms
  needs a new yes from users, raise `TERMS_VERSION` in `RatchetSettings.kt`. If the IDE sends anything new, change the privacy policy first.

The repository settings that it needs, once:

1. **Settings | Pages | Source:** GitHub Actions.
2. **Settings | Environments | github-pages:** allow the branch `website` to deploy. GitHub allows only `main` by default.
3. **Settings | Pages | Custom domain:** `ratchet-ide.dev`, before the DNS records exist. Then **Enforce HTTPS**, once GitHub
   has the certificate.

And in DNS:

| Name | Type | Value |
|---|---|---|
| `@` | A | `185.199.108.153`, `185.199.109.153`, `185.199.110.153`, `185.199.111.153` |
| `@` | AAAA | `2606:50c0:8000::153`, `2606:50c0:8001::153`, `2606:50c0:8002::153`, `2606:50c0:8003::153` |
| `www` | CNAME | `jonnyzzz.github.io` |
| `_github-pages-challenge-jonnyzzz` | TXT | from the account's **Settings | Pages | Add a domain**. Keep it, so that nobody else can take the domain on GitHub |

DNS is at Cloudflare. As of 2026-12-22 the domain is proxied there, so visitors get Cloudflare's certificate, and GitHub has
none and says that the domain isn't eligible for HTTPS. For GitHub's own certificate, and Enforce HTTPS, set the records to
**DNS only**. Browsers open `.dev` domains only over HTTPS, so the site is then unreachable until GitHub has the certificate.

### Subscriptions

For Ratchet IDE, as payment links of Stripe. They are on since 2026-12-22, and sell its development in advance: there is only a preview.

| Offer | Price | Payment link |
|---|---|---|
| Monthly | EUR 12.99 a month | `plink_1UpWIcKreBQXYrvDRygr3O51` |
| Yearly | EUR 126.89 a year | `plink_1UpWIdKreBQXYrvDwJCmQpaa` |
| A year as a gift | EUR 126.89 once | `plink_1UpWIrKreBQXYrvDv8dGyxmM` |
| To activate a gift | Free for 365 days | `plink_1UpRgHKreBQXYrvDjvh0346B`, a turned-off example with the old name |

**License keys:** subscribers were promised one with the first release. [The license service](../service/README.md) makes them, and isn't deployed yet.

**Each gift needs work by hand**, since nothing on the site runs code. After a payment for a gift, in Stripe:

1. Create a payment link like the example: the yearly price, a free trial of 365 days, no payment method needed for the trial,
   cancel if there is none at its end, and at most 1 payment. The API can copy all of its settings.
2. Send the link to the buyer's email address from the payment. Never publish it: whoever opens it first gets the year.

The recipient's subscription then ends after the year, unless they have added a payment method.

**Canceling:** subscribers do it in Stripe's customer portal, configuration `bpc_1UpY0CKreBQXYrvDPLInfHV6`. Its login page is linked on the website and
in the terms, and sends a link to the address of the subscription. It ends the subscription with the period that is paid for. Emails to
gewerbe@jonnyzzz.com are only for when that fails. The website explains the steps under `#cancel`: change it together with the settings of the portal.
**The portal gives no money back.** Withdrawals in the first 14 days come by email to gewerbe@jonnyzzz.com: if the buyer still has the right, cancel at once and
refund it in Stripe within 14 days.

**The 14 days, before sales start:** the right to withdraw from a digital product ends only if the buyer agrees to that before paying, and gets a confirmation by email
(§ 356 (6) BGB). The payment links don't ask for it yet. Set `consent_collection.terms_of_service=required` and `custom_text.terms_of_service_acceptance`, and only
once the license key really comes at once. Gifts too.

**Nothing is on sale until the IDE has a full release.** The website's buttons are off, with a tooltip that says so (2026-12-22). To turn them on, put back
the links to the payment links, and change section 4 of the terms.

## Ratchet IDE

`ide/` builds our own IDE from the source of the IntelliJ Platform. [Its README](../ide/README.md) says how, and
[LEGAL.md](../ide/LEGAL.md) has the decisions about other people's code. Read that before you add anything to the IDE.

- **Bundle nothing that isn't built from open source**, and nothing from Marketplace.
- **Change other people's source only with a patch in `ide/patches`**, one for each reason, with the reason at its top. If a patch doesn't fit after an
  update of the platform, make it anew from the changed source with `git diff`.
- **The Bazel plugin compiles against our own platform**, `ide/product/sdk`, and its build can't reach JetBrains' servers for IDEs and plugins. To bring back
  its modules for Java, Kotlin or Python, add those plugins from intellij-community to the IDE and the SDK, after a review of their licenses.
  Those for Go and Code With Me need proprietary plugins, so they stay out.
- **The IDE has no JetBrains Marketplace.** Its address in `RatchetApplicationInfo.xml` leads nowhere on purpose. (2026-12-22)
- **`smoke.py` uses a file in the visible IDE, twice:** without an answer to the question about usage statistics, and with a yes. Only the second
  may ask PostHog's server.
- **`smoke.py` fails if the IDE asks for a server that isn't in its list.** Name a new one in the privacy policy first.
- **What `verify.py` reports is new to the IDE.** Find out its origin and license first, and only then add it to `components.txt`.
- **A bundled plugin is read more strictly than an installed one.** Every module in its `plugin.xml` has to be there, or the IDE
  leaves the whole plugin out with only a warning in the log. So `smoke.py` compares the loaded plugins with the list.
- **The name Ratchet IDE isn't cleared by a lawyer yet**: see the open points in LEGAL.md.

- **The IDE never stops working without a subscription.** It asks once how it is used, has a trial of 30 days for use at work, and then reminds.
  The terms, and not the code, decide who needs a subscription.
- **License keys are signed with Ed25519.** The IDE has only the public key. `ide/test/test.sh` checks that it and the service agree.
- **Analytics need a yes** that nobody has selected for the user, and a random ID that is made only then. It is pseudonymous data, not anonymous.
  Only the plugin has code for them: it asks, keeps the answer in its persisted state component `Answer`, and sends. The IDE has none.
  `RATCHET_IDE_ANALYTICS=0` or `DO_NOT_TRACK=1` forbids them on a computer, whatever the settings say.
- **Values in `ratchet-ide.properties` are public.** Empty ones turn their feature off, as all are now.

## Decisions

- **No LSP client, and no download or build of Rattle's tools**, until there are official binaries for every operating
  system. Then the plugin is to download one. Until then, language features go into the plugin's own PSI. (2026-12-21)
- **The IDE bundles the platform's LSP client and its settings**, so that users can connect `antt lsp` themselves. The plugin
  still has no LSP code. (2026-12-22)
- **The plugin runs `bazel`, `antt` and `rattle_format` only from the `PATH`, and only when asked to**: by an icon in the gutter or Reformat
  Code. `antt fmt` gets the file itself, since it finds the project's operators by the path. (2026-12-22)
- **GitHub Releases is where the IDE's downloads are**, since 2026-12-24 those of ratchet-ide, each with its sources next to it. (2026-12-22)
- **The IDE has the plugin's version, and the platform's build number**, as Android Studio does. (2026-12-22)
- **The IDE takes the plugin from its GitHub release** and doesn't build it, so both are the same file. The plugin comes out first, and the IDE after it. (2026-12-23)
- **Learning Rattle in the IDE** is [an epic](https://github.com/jonnyzzz/ij-rattle/issues/5). Copy nothing from the course
  until its author allows it.
- **`.rs` files stay with the IDE's Rust support.**
- **The website sends no gift cards.** The giver copies the link and sends it with their own app. German courts count a "tell a friend" email that a company's server sends as the
  company's own unasked advertising (BGH, September 12, 2013, I ZR 208/12). So add no form that sends one, no reward for sharing, and no advertising to the text of the share button. (2026-12-23)
- **"Treat me to a coffee" on the gift cards gives nothing in return** and isn't called a donation (*Spende*), since no tax-privileged organization gets it. A reward for it would make it a sale. (2026-12-23)
- **The gift cards name "IntelliJ-based IDEs"** and not Android Studio: Google wants a notice next to each use of "Android", which a picture in a messenger can't have. (2026-12-23)

## Current state

As of 2026-12-24:

- **1.143** is the newest release, and is on JetBrains Marketplace as [plugin 37607](https://plugins.jetbrains.com/plugin/37607-rattle-and-antt).
  1.141 has an older name and plugin ID, and isn't immutable.
- **1.143 is the first version with analytics.** PostHog's setting "Discard client IP data" is on, and has to stay on, as the
  privacy policy says.
- **The website is live** at its new domain. Still open: `www` leads to a 404, the domain isn't verified in the GitHub account, and
  Enforce HTTPS is off, as [above](#website).
- **"No AI features" is checked** in the older draft of 1.143, for Linux: no assistant, no model, and nothing registered for AI completion. The Terminal has unused code and icons for Claude Code, Codex and Junie, but the module that lists
  them isn't in intellij-community, so nothing shows. Take them out in the next version, and look again after an update of the platform.
- **Ratchet IDE is built and released in [ratchet-ide](https://github.com/jonnyzzz/ratchet-ide)** now. The website and the README here link to its newest preview, [263.9005.84.200](https://github.com/jonnyzzz/ratchet-ide/releases/tag/ide-v263.9005.84.200), and put the plugin first.
  The first preview, [1.143](https://github.com/jonnyzzz/ij-rattle/releases/tag/ide-v1.143), stays here.
- **The Publish workflow works.** It ran for the first time for 1.143. JetBrains approves each update before people see it.
- **Untested:** the plugin next to [another one called Rattle](https://plugins.jetbrains.com/plugin/37583)
  (`ai.dev.tools.rattle.rattle`), which is for the same files.
- **The screenshots and the [video](https://youtu.be/Q4tq-J0325A)** show 1.142 and Rattle's `exprc` example. The script that
  made them isn't in the repository. `docs/screenshots/tool/make.py` makes new ones, such as `usage-counts.png`, in Ratchet IDE. The video doesn't show the counts yet. Marketplace wants at least 1200 × 760 pixels, and these are 2560 × 1600.
