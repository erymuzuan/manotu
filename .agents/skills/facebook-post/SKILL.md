---
name: facebook-post
description: >-
  Create and publish a post on the Manotu Facebook page: design the post as a board on the Manotu design
  canvas (Marketing page), capture real app screenshots, get the owner's OK, then publish as the Manotu
  Page using the built-in Browser. Share the published post to the groups the owner specifies.
  Use it whenever the user asks for a Facebook post,
  announcement, launch post, feature post or "share this on our page" for Manotu (e.g. "post the new route
  options on Facebook", "buat posting FB untuk jemputan kahwin", "add the store links to the page", "edit
  yesterday's post"), even if they only mention the design board, only the screenshots, or only Facebook.
  Not for Instagram/TikTok content or for the manotu.app website.
---

# Posting on the Manotu Facebook page

Prepare accurate release claims, real app screenshots and the exact caption for the owner's approval.
Use the signed-in Facebook session in the Codex built-in Browser to publish and verify the post.

## The fixed pieces

| | |
|---|---|
| Design canvas | https://claude.ai/artifact/ACREFiVNz9gNyAbundwPWB, page `marketing` ("Marketing"), Facebook row starts at y = 5400 (boards `FbLaunch`, `FbMertua`, `FbKahwin`, …, 680 px wide, 80 px apart) |
| Board template | `assets/fb-post-board.dc.html` (Facebook card mockup: page header, caption, image grid, link card, reactions) |
| Publishing | Built-in Browser in Codex, signed-in Facebook session, **Manotu** Page identity |
| Store links | Read from `site/manotu/download/index.html` and verify actual public availability. Use the public App Store listing for released iPhone builds and label TestFlight as beta. Label a Play preview or pending rollout accurately. |
| Content rules | the `mkN1` note on the Marketing page, `docs/privacy-promise.md`, and AGENTS.md (privacy rule, approved-dependency disclosure) |

## Workflow

### 1. Pin down the message
Work out the one feature or situation the post is about and who it speaks to (a driver, a family organizing a
kenduri, a festival trip…). Read the design page or docs for that feature so every claim is true *today*:

- If the feature is merged but not in a store build yet, say it is coming ("Akan tiba dalam kemas kini
  Android dan iPhone yang akan datang"), never "out now". Check `git log` / the last release tag if unsure.
- Privacy claims must match `docs/privacy-promise.md` word for word in meaning. Don't claim "no data at all"
  (the server gets public reports and anonymous speeds), and don't call the app "100% open source".
- Malay first, addressing the reader as "anda"; add a short English paragraph when the post announces a feature.
- No invented numbers, testimonials or reviews; no competitor names or logos; no real people's faces.

### 2. Capture real screens
Real app screens sell better than mockups and keep the post honest. Read `references/screenshots.md`.
The short version:

- Prefer **your own iOS simulator** with a temporary UI test (fixed demo location, `-AppleLanguages (ms)`),
  exported from the `.xcresult`. It is repeatable and never shows anyone's real location.
- The app's own published store screenshots are also suitable when they show the feature accurately. Inspect
  them as you would a new capture and crop away any location or account detail unrelated to the post.
- The S24 and the iPhone are real phones: their screenshots show the owner's real position, recents and
  notifications. Only use them with a fake location / demo data, and check every pixel before using one.
- The iPhone is often lent to another Codex session. Ask the owner before using it and give it back.
- Never use screenshots that show personal chats (WhatsApp), contacts, Home/Work, or a real address. The
  Facebook feed and the Gallery picker also show other people's posts and the owner's personal photos: keep
  those screens out of anything you save or share.
- Delete the temporary UI test afterwards and never commit it; restore any file you appended to.

### 3. Design the board on the canvas
Load the Design artifact instructions by reading the canvas (`Artifact` read on the URL) before writing, then:

1. Upload the screenshots as canvas assets (`Artifact` publish with `asset: true`, `file_paths`) and use the
   returned `/_blob/<id>` URLs verbatim.
2. Facebook's grid crops tall phone screenshots: with 3–4 images each shows only its middle band. Pick
   the images knowing that (or crop them to the part that matters, or use 1–2 images), and check the real
   composer grid in step 5 before posting.
3. Copy `assets/fb-post-board.dc.html` to `project/Fb<Name>.dc.html`, fill in the caption and images, and set the
   board size to fit (680 wide; height grows with the caption).
4. Add a `boards` entry (page `marketing`, next free x in the Facebook row, a descriptive `title`) and its
   `order` slot in `project/canvas.json`; keep every other key. Re-read `canvas.json` right before
   publishing (other sessions edit the canvas too). Publish both in one call.
5. Show the owner the board link and the exact caption in chat. Use placeholders for unverified URLs in drafts.
   If the canvas tools cannot publish the source files, save a local preview from the board template and tell
   the owner where to review it.

### 4. Get the owner's OK
Posting publishes to the public. Before touching Share, have an explicit "yes, post it" from the owner for
*this* post in this conversation (a design approval or an earlier post's approval doesn't carry over). Edits to a
live post need the same: show the new text and get an OK before Save. If the caption changes in a meaningful
way after the OK, show it again.

### 5. Publish in the built-in Browser

1. Read the built-in-browser skill and use its supported controls. Open Facebook in the existing browser
   session. If Facebook asks for authentication, leave the tab open for the owner to sign in.
2. Open the account's profile selector and switch to **Manotu** if needed. Verify **Manotu** is the author
   in the composer before adding the caption or images.
3. Paste the exact approved text and verify the line breaks, brand names and URLs. Use Facebook's
   Photo/video control and the browser's documented upload flow to attach the reviewed screenshots in order.
   Remove any automatic link preview if it displaces the screenshots.
4. Verify the composer shows the intended images, **Public** audience and the **Manotu** Page as author.
   Check the AI label matches the media. Publish once after the owner has approved the exact draft.
5. Verify the live Page post by its caption, screenshots and working store links. Save its permalink and
   a screenshot of the post. Leave paid boosting alone unless the owner separately requests it.

**Editing a live post:** Open its permalink and read the current caption first. Use the post menu's
**Edit post** control. Show the owner the proposed wording, then save the approved edit and verify the live result.

### 6. Share the published post to groups

1. Check the posting rules for each group the owner named. Skip shares the rules prohibit. Use the live Page
   post's **Share** control to select the group. If the group option is absent, paste the Page post link into
   the group's composer and verify Facebook attaches the original post. Confirm the group and Page identity.
2. Share once per group. If the Page cannot post to a group, get the owner's approval before sharing
   from a personal profile. Keep the original Page post attached to the share.
3. Verify each share from its permalink or the group's **Your content** view. An immediate feed insertion
   can disappear after moderation. Report published, pending, declined and removed shares as shown there.
   Record working permalinks and leave removed shares alone unless the owner requests a revised submission.

### 7. Report back

Give the owner the Page post permalink, the board or preview link, the exact store URLs, the result for each
requested group and any concrete blockers or changes to the draft. Return any borrowed screenshot devices.
