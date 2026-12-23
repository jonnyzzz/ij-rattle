# The theorems on the gift cards

Each file in [`src`](src) is one theorem, and one card on https://ratchet-ide.dev/gift.html. AnTT checks them all.

## Add yours

1. [Open the template](https://github.com/jonnyzzz/ij-rattle/new/main/website/proofs/src) from the button on [the page](https://ratchet-ide.dev/gift.html), or copy [`template.antt`](template.antt).
2. Name the file after the theorem, in `UpperCamelCase`, such as `NextYear.antt`. The card's address comes from it: `gift-next-year.html`.
3. Fill in the lines at the top:

   | Line | What it is | At most |
   |---|---|---|
   | `says` | What the theorem says to a friend: one kind sentence, in English | 70 characters |
   | `theorem` | The statement, short enough for the card, and exactly as it stands in the last definition | 32 characters |
   | `plain` | What it says, for somebody who doesn't know AnTT | 220 characters |
   | `picture` | `dolls` (there is a bigger one), `globe` (turned the right way up), `birds` (they change places), `mirror` (the same twice) or `stockings` (put in order) | |
   | `by` | Your name on GitHub, if you want it on the page | |

4. Write the proof. The page shows the last definition in the file. Keep its lines under 38 characters, so that they fit on a phone.
   Say in a comment above each step what it does, in words that need no AnTT: the page shows these comments too.
5. Open the pull request. The workflow "Gift proofs" checks the proof.

The theorem has to be true of what the card says, at least with a smile. No axioms, no holes, and no jokes at somebody's expense.
As for every change, the [Contributor License Agreement](../../CONTRIBUTING.md#contributor-license-agreement) applies.

## Check them yourself

With [`antt`](https://github.com/anthropics/rattle/blob/main/antt/README.md) on your `PATH`, and Rattle's repository in a folder next to this one:

```sh
python3 website/gifts.py    # writes src/Lib.antt, the list of the files
cd website/proofs
antt check src
```

## How the plugin shows them

The cards promise that one can read the proofs in the IDE, so [`GiftsTest`](../../src/test/kotlin/com/jonnyzzz/rattle/GiftsTest.kt) opens each file with the plugin: it has no errors, and each name leads to where it is from. For
all names in a new theorem, give it AnTT's library:

```sh
./gradlew test --tests '*GiftsTest*' -PrattleSources=../rattle
```

The page has the plugin's colors, from [`colors`](colors). The same test writes them. Without such a file, the code on the page has no colors.

## After merging a new one

1. `./gradlew test --tests '*GiftsTest*' -PupdateGifts` writes `colors/<Name>.txt`.
2. `website/build.sh`, then `python3 website/gifts.py --pictures`, which needs Chrome, draws two pictures in `website/cards`. Messengers show `<name>-you.png` with a link to the card, and the page puts the names on `<name>-plain.png`. Until then, the link has the picture of `gift.html`.
3. Commit both.
