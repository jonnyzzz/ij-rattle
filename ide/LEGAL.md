# What Ratchet IDE is made of, and on what terms

The decisions about other people's work in Ratchet IDE. Each has its source and the check that holds it. Change a decision
here first, and then in the build. This is not legal advice, and a lawyer hasn't reviewed it.

## Decisions

| # | Decision | Why | Held by |
|---|---|---|---|
| 1 | The IDE is built from the source of [intellij-community](https://github.com/JetBrains/intellij-community), at the commit in `versions.properties`. No JetBrains build of an IDE is repackaged. | JetBrains' own code there is under Apache 2.0, and JetBrains [says](https://www.jetbrains.com/opensource/intellij-platform/) that it allows "royalty-free commercial and non-commercial products on it, including fully-fledged IDEs". `LICENSE.txt` there also has the "JetBrains Open-Source Build Terms". They describe the open-source builds of IntelliJ IDEA and PyCharm, and this is an independent product with its own name. Third-party parts have their own licenses: decision 10. | `build.sh` takes only that commit |
| 2 | The Bazel plugin is built from the source of [hirschgarten](https://github.com/JetBrains/hirschgarten), Apache 2.0. The plugin's ZIP from Marketplace is never bundled. | A binary from Marketplace is under the agreement that its page there names, which may not allow passing it on. | `build.sh`, `verify` |
| 3 | The Bazel plugin compiles against our own platform, built from intellij-community (`product/sdk`), and not against IntelliJ IDEA Ultimate and the plugins that its own build downloads. Its modules for Java, Kotlin, Go, Python, Code With Me and others are left out. | Those are proprietary, and our IDE doesn't load the modules. | `patches/bazel-plugin`: its build can't download from JetBrains' servers for IDEs and plugins |
| 4 | Every other bundled plugin is built from intellij-community. Nothing from `intellij-plugins`, Ultimate or Marketplace. | Same as 1 | `verify` has the list of allowed plugins |
| 5 | The runtime is JetBrains Runtime, as JetBrains has built it, unmodified. | It is under GPL 2.0 with the Classpath Exception, and not the LGPL. It can be passed on, also with a paid product, together with its license files and its source. The build says that it is from commit 26c0a0fb0050, which is the tag in `sources.txt`. JetBrains also has a build with the browser inside, `jbr_jcef`. The same licenses apply to that browser, and we would have to change the runtime to leave out Microsoft's files, so we take the two apart. | `verify`: `jbr/legal` is there. `sources.txt` has the exact source, which the release gets |
| 5a | The browser is JCEF, as JetBrains has built it but without Microsoft's files (decision 14), in the platform's own plugin for it. It has CEF and Chromium (BSD), with FFmpeg (LGPL 2.1) and many more libraries. | The IDE needs it, for example for Markdown's preview. The licenses allow passing it on with their texts. FFmpeg's also asks for its source, and for a way to use a changed version: CEF's library is a file of its own that the IDE loads, and `legal/SOURCES.txt` says how to build and replace it. | `verify`: Chromium's credits are there. `sources.txt` has the sources of JCEF, Chromium and FFmpeg |
| 6 | The name is **Ratchet IDE**, by Eugene Petrenko, and the domain ratchet-ide.dev. No name has a JetBrains or an Anthropic mark in it, and "unofficial" is on the splash screen, in the description and on the website. | JetBrains' [brand guidelines](https://www.jetbrains.com/company/brand/) forbid its marks in names, imitation, and implied endorsement. Apache 2.0, section 6, grants no trademarks, neither JetBrains' nor Anthropic's. | `verify` |
| 7 | The icons, the splash screen and the installers' pictures are our own. JetBrains' product logos aren't in the result. | Same as 6 | `verify` looks for the logos by name. The platform's icons stay, without those that show a mark of JetBrains |
| 8 | JetBrains' agreements and privacy policy are left out, and the product turns off its statistics and error reports. Without a patch, the platform would still get the settings for its statistics from JetBrains at each start. | They are contracts with JetBrains, which isn't the vendor. | `verify`, `patches/platform`, and `smoke.py`, which fails if the IDE asks a server that isn't in its list |
| 9 | **JetBrains Marketplace is off.** The IDE doesn't look there for plugins or updates, and sends it nothing. Users can install a plugin from a file, or add a repository. Our own plugin comes with the IDE. | Marketplace's terms are made for JetBrains' products and free plugins, and nobody has told us that a paid IDE of others may use it. | `RatchetApplicationInfo.xml`, `verify` |
| 10 | Third-party libraries are listed with their licenses, inside the IDE and as an SPDX file in the release. The platform's own list leaves out JetBrains' libraries and native files, so `components.txt` has every package and native file. | Apache 2.0, section 4, and the libraries' own licenses | `verify`, `spdx.py` |
| 11 | Nothing is taken from Cursive, Android Studio or another IDE on the platform. | We don't need it, and Cursive isn't open source | Review |
| 12 | The code in `ide/` is our own, under Apache 2.0. Where the platform's API needs a certain shape, it follows the open-source products in intellij-community, and says so. | | Review |
| 12a | Other people's source is changed only by the patches in `patches`, one for each reason. The rest is new files of ours. | So that anybody can see what we changed, as Apache 2.0, section 4(b), asks. | `build.sh` takes the pinned commits and applies them |
| 13 | Left out for lack of a license: the terminal's trained model for completion (`completion-ranking-sh`) and its database of commands (`completion-db-with-extensions`). JetBrains publishes both without a license. | Being downloadable isn't permission. | `patches/platform`, `verify` |
| 14 | The browser for Windows x64 has Microsoft's `d3dcompiler_47.dll` and `dxil.dll`, as JetBrains has built it. On ARM, `d3dcompiler_47.dll` is left out: Windows 11 has it itself. | Without their signatures, all have the same content as the files in `Redist\D3D` of the [Windows SDK](https://www.nuget.org/packages/Microsoft.Windows.SDK.CPP): 10.0.26100.7705 for the first, 10.0.26100.1 to 10.0.26100.4948 for the second. They aren't from the Visual C++ runtime. [Microsoft's list](https://learn.microsoft.com/en-us/legal/windows-sdk/redist) allows passing both on for x64, under the SDK's license that the publisher has accepted, and doesn't name ARM. | `patches/platform`, `components.txt`, `verify`, [review](reviews/2026-12-23-codex.md#microsoft) |
| 14a | Kept, although proprietary: Microsoft's C and C++ runtime files in JetBrains Runtime for Windows, unmodified. | The runtime doesn't start without them, and neither JetBrains nor OpenJDK avoids them. They are on Microsoft's lists of [Distributable Code](https://learn.microsoft.com/en-us/visualstudio/releases/2022/redistribution), and the [license of the Windows SDK](https://learn.microsoft.com/en-us/legal/windows-sdk/license), 2(a), lets those who have accepted that license pass the files on with their programs. **JetBrains' own right doesn't cover us by itself**, so the publisher needs one: see the open points. It wants users to agree to terms that protect the files: section 2 of our terms. JetBrains' runtime names no such files in its `legal` folder, so `NOTICE.txt` and the terms do, in a list of everything that only the builds for Windows have. The programs of the platform itself have the C runtime linked in (`/MT`, `crt-static`). | `NOTICE.txt`, the [terms](https://ratchet-ide.dev/terms.html) |
| 15 | Left out for their content: TextMate (grammars under many licenses), GitHub and GitLab (JetBrains' accounts for signing in), Grazie and the MCP server (LGPL 3 libraries, language models). | Each needs a review of its own first. | `verify` |
| 16 | LSP support is the platform's own client and the plugin LSP Connection Manager, both from intellij-community. | Apache 2.0 | `verify` |
| 16a | The documentation from MDN stays, with its attribution. | CC-BY-SA 2.5 allows it with attribution and the same license. | `license-texts.txt`, `NOTICE.txt` |
| 17 | **JetBrains Marketplace Licensing** (`com.intellij.marketplace`), which paid plugins need, isn't in the IDE. | It is proprietary, under JetBrains' user agreement. | `verify` |
| 18 | The source is free for every use. The **ready-made builds** have [terms](https://ratchet-ide.dev/terms.html): free for personal use, and a subscription for use at work after 30 days. | Apache 2.0, section 4, allows own terms for a work as a whole that is built from it. It doesn't allow taking back what it grants for the source, so the terms say that a build of one's own is free. For the GPL and the LGPL, they allow changes, reverse engineering for debugging them, and passing those parts on. | Review by a lawyer: open |
| 19 | The bundled plugin sends usage analytics to PostHog in the USA only after a yes, with a random ID, at most every 12 hours and only while Rattle or AnTT files are in use. The plugin asks on the first use, as in every IDE. The IDE itself has no code for it. `RATCHET_IDE_ANALYTICS=0` or `DO_NOT_TRACK=1` forbids it for a computer, over any setting. | The EU's ePrivacy rules ask for consent before something is stored on or read from a user's computer that the service doesn't need, so a way to opt out isn't enough. An ID that stays the same is personal data under the GDPR. | the plugin's `Usage.kt` and `UsageTest`, `smoke.py`, the [privacy policy](https://ratchet-ide.dev/privacy.html) |
| 20 | Each file of JetBrains that we change says so: a comment in the source, the description of the Terminal and Bazel plugins, and a list in `NOTICE.txt`. | Apache License 2.0, section 4(b). Packaging drops the comments of a `plugin.xml`, so a comment alone isn't enough there. | `patches/`, `verify` |
| 21 | Previews are free for every use, also at work. | Nobody can buy a subscription yet. | `Config.PREVIEW`, [terms](https://ratchet-ide.dev/terms.html#preview) |

## What the release has to have

- In `license/`: `LICENSE.txt`, `NOTICE.txt`, `SOURCES.txt`, the list of third-party libraries, `license-texts.txt`,
  `component-notices.txt` and `chromium-credits.html`
- In `jbr/legal/`: the runtime's licenses
- Next to the downloads: an SPDX file for each, the source archives of `sources.txt`, and `SHA256SUMS`. `verify.py` checks for each system that the runtime and the browser name
  the same commits and versions. FFmpeg's is the one in Chromium's `DEPS`: compare them again when Chromium changes

`verify.py` checks the first two in each download, and the workflow adds the rest.

## Reviews

Codex reviewed the plan and then a real build, on 2026-12-22. After the second review: the source may be published, and
downloads not before the open points are settled. So the workflow encrypts its builds.

**On 2026-12-23, Codex reviewed six questions on their own,** for a free preview: the name, the LGPL parts of the browser, the runtime, the platform's files,
our changes, and Microsoft's two files in the browser: [the answers](reviews/2026-12-23-codex.md). One blocker: files that we change didn't say so, against section 4(b) of the Apache License. That is fixed, and `verify.py` checks it. It also found
JetBrains' logo in the report about indexing, and the logo of Code With Me: both are out. The others had no reason against a free preview.
**Eugene Petrenko, the publisher, decided the same day to publish free previews as they are,** with the points below open, to keep the name Ratchet IDE,
and to keep JetBrains' builds of the runtime and the browser unchanged.

A later review the same day was about the terms, the privacy policy, analytics and the browser. Its results:

- **No sentence of JetBrains' terms is copied.** They were only a checklist.
- **Analytics stay off until the user says yes,** everywhere. In the EU, a variable to switch them off isn't enough, because an ID is stored on
  the computer. The variables are there in addition.
- **We may sell an IDE with JetBrains' runtime and browser,** and don't have to rebuild Chromium ourselves. We do have to give everything that
  others need to rebuild it with changed LGPL parts, and that isn't proven yet.
- **JetBrains' own builds of the Bazel plugin can't be bundled.** They are only on Marketplace, under the
  [Toolbox User Agreement](https://www.jetbrains.com/legal/docs/toolbox/user.html), which can't be sublicensed and forbids providing the product to others. There are no
  builds on GitHub. So we build it from its Apache 2.0 source.
- **The Bazel plugin** no longer needs JetBrains' proprietary SDK. `build.sh` checks its inputs.
- **Selling before the release** needs more than the website has. See the open points.

## Open points for a person

- **The name "Ratchet IDE" isn't cleared by a lawyer.** It replaces an earlier name with "Rattle", Anthropic's name for its language, and
  still sounds like it. Other developer tools are called Ratchet. Only the US register was searched, on 2026-12-22: no mark there is for a
  development environment of that name. The EU's register is still to search:
  its search didn't open for Codex, and a web search found no such mark.
- **Sounds, icons and word lists** of the platform have no license of their own. We rely on the license of their repository.
- **The versions of some native files** in the platform can't be matched to an exact commit of their source.
- **LGPL parts inside Chromium:** whether its sources and our description are enough to rebuild them hasn't been tried.
- **Some word lists and generated data in libraries**, such as cglib's `words.txt`, have no origin written down.
- **Microsoft's runtime files on Windows (14a):** settled for now. Eugene Petrenko, the publisher, accepted the licenses of Visual Studio Community and of the
  Windows SDK on 2026-12-23. They allow [free and paid apps](https://visualstudio.microsoft.com/vs/community/). Check again when something of this changes:
  - **Visual Studio Community** is for an individual, or for up to five users in an organization with at most 250 PCs and 1 million US dollars of revenue a year. Beyond
    that, the publisher needs a paid edition, or JetBrains' written word that we may pass the files on.
  - **The SDK's license** wants us to keep the files unchanged and on Windows only, to bind users to terms that protect them, to use none of Microsoft's marks in our name, and
    to **answer for claims against Microsoft** that come from our program, with the lawyers' fees.
- **Selling to consumers in the EU:** the website needs a delivery date for the IDE, a "withdraw from
  the contract" function online (required since 2026-06-19), and prices that say if VAT is included. Subscriptions aren't on sale until then. Canceling works in Stripe's
  customer portal, which asks subscribers to sign in: German law may want a way without that.
- **Is the subscription "digital content" or a "digital service"?** Only for content does the right to withdraw end when the buyer agrees to get it at once. For a
  service that is updated all the time, it may stay for the whole 14 days. The EU court decided so for a
  streaming subscription that adapts to its user ([C-234/25](https://curia.europa.eu/site/upload/docs/application/pdf/2026-07/cp260097en.pdf), 2026-07-09).
  A lawyer has to say which one ours is.
- **Contracts for the data:** the data processing agreements with PostHog, Stripe and Cloudflare, and what the transfer to the USA is based on.
- **A lawyer's review** of the terms and the privacy policy, after that.
- **The runtime says that its source had changes** when it was built: `26c0a0fb0050+`, for all systems. The `+` also stands for new files, such as those
  that a build makes. JetBrains' scripts patch the source only for the runtime with the browser inside, which isn't ours, and that patch is in the archive too. Only JetBrains can say
  if there was anything else.
- **Signing:** see the README. Without certificates, macOS and Windows warn about the downloads.
