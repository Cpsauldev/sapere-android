# Privacy policy of Sapere

Last changed on January 2, 2027.

This policy explains which data Sapere, the Android app for notebooks and books,
processes, and what happens to it. It follows Regulation (EU) 2016/679 (GDPR) and
the Spanish Organic Law 3/2018 (LOPDGDD).

## At a glance

- **Do I have to create an account?** No. Sapere doesn't have accounts of its own.
- **Where are my notebooks and books?** On your device. The developer doesn't
  receive them and can't see them.
- **Are there ads or trackers?** No, and your data isn't sold.
- **What does the developer receive?** Only crash reports, if you accept them, what
  you write to them and, if you leave a tip, who leaves it and how much it is.
- **Does anything else leave the device?** Only if you use a feature that needs it:
  syncing, backing up, asking the AI, or downloading voices and dictionaries. That
  data goes straight from your device to the service that you choose.

## 1. Who is the controller of the data?

| | |
|---|---|
| **Controller** | Saúl Castellano Pacheco, developer of Sapere (cpsauldev) |
| **Country** | Spain |
| **Email for privacy matters** | [hello@cpsaul.com](mailto:hello@cpsaul.com) |

There is no data protection officer, because it isn't mandatory in this case.

The developer is the controller of the data that they receive, which is the one in
sections 2.1 to 2.5. With the features in section 3, your device talks directly to a
service that you choose, and the developer receives nothing. Each service processes
that data under its own policy.

## 2. Which data does the developer receive, what for, and for how long?

### 2.1. Crash reports

They're off until you accept them. The app asks you once, and not every version has
them. When the app closes unexpectedly or stops responding, it sends:

- What failed, where in the code, and when.
- The version of the app and of Android, and which store or app installed it.
- The model of the device and its state, such as its language, screen, processor, and
  memory.
- The country, the region, and the approximate city. The server works them out from
  your IP address when it receives the report, and doesn't keep the address with it.

They don't have your notebooks, your books, their names, what you did before, or an
identifier of you or your device.

- **Purpose**: to find and fix failures.
- **Legal basis**: your consent (Article 6(1)(a) of the GDPR). You can withdraw it at
  any time in Settings › Privacy › Diagnostics › "Send crash reports". The app stops sending
  them at that moment, and deletes the ones that were waiting.
- **Retention**: each report is deleted after 90 days at most.

### 2.2. What you send

If you write to the developer, they receive your email address and what you tell
them. "Share diagnostics" creates a text file with the model of the device, the
version of the app and of Android, some settings, and the latest failures, without
your notebooks or their names. It doesn't leave the device until you send it, and you
choose who gets it.

If you join the test on Google Play, they receive the email address of your Google
account, through a Google group and a Google form, to send you a code and answer you. The
other members of the group can't see it. Google processes that data under its [privacy
policy](https://policies.google.com/privacy).

- **Purpose**: to answer you, solve the problem and, if you join, organize the test.
- **Legal basis**: the legitimate interest in answering whoever writes
  (Article 6(1)(f) of the GDPR) and, if you exercise a right, the legal obligation to
  respond (Article 6(1)(c)).
- **Retention**: until your question is solved and one year after that at most,
  unless a law requires keeping it for longer. The email address that you join the test
  with is deleted when it ends.

### 2.3. Tips

You can support the development on [Ko-fi](https://ko-fi.com/cpsauldev). It's voluntary
and changes nothing in the app. The link opens its page in the browser, without sending
it any of your data from Sapere. You pay there, with PayPal or a card, and the developer
doesn't receive the full details of your card.

So as not to ask you for a tip too soon or too many times, the app keeps on how many
different days you have used it, when it asked you, and whether you opened the page of
Ko-fi or the one of GitHub. That stays on your device and isn't sent to anyone.

They do receive your name or nickname, your email address, the message that you write,
and the date and the amount. Depending on how you pay, also your legal name, the address
of the card, and some details of your bank. Your name, the message, and the amount can be
seen on the Ko-fi page, depending on what you choose there.

- **Purpose**: to receive the tip, thank you for it, and comply with taxes.
- **Legal basis**: handling the tip that you decide to leave (Article 6(1)(b) of the
  GDPR) and tax obligations (Article 6(1)(c)).
- **Retention**: for as long as tax laws require.

Ko-fi belongs to Ko-Fi Labs Limited (United Kingdom), and processes your data under its
[privacy policy](https://more.ko-fi.com/privacy). The payment goes through PayPal or
Stripe, which have their own.

### 2.4. The website

The website of Sapere has no cookies, forms, or statistics. It's hosted on GitHub Pages, and
GitHub logs the IP address of its visitors for security, under its [privacy
statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement).
The developer doesn't receive those addresses. The legal basis is the legitimate
interest in offering the page securely (Article 6(1)(f) of the GDPR).

### 2.5. F-Droid downloads

If you install or update Sapere from its F-Droid repository, the download goes through
Cloudflare, which processes your IP address to deliver the file and protect the service.
The developer only keeps how many downloads each version has per day, and whether they
are made with the F-Droid app. Your IP address isn't kept, or anything else that
identifies you. The legal basis is the legitimate interest in offering the downloads
securely and knowing how many there are (Article 6(1)(f) of the GDPR).

## 3. Which data goes to the services that you choose?

None of these features is on until you use it.

### 3.1. Syncing with Nextcloud

You choose the server. The app sends it your notebooks, with their images, PDFs, and
recordings, your books, with what you do in them, and a copy of the app's settings
with the model of the device. Everything, also the names, is encrypted on the device
first. It also saves the key there, encrypted with your encryption password.

The server can see your user name, your IP address, how many files there are, their
size, and when they change. The connection is always encrypted: the app only
accepts servers with `https://`.

### 3.2. Syncing with Drime

If you connect your account, the app sends Drime your notebooks, with their images,
PDFs, and recordings, and your books, with their cover, title, author, and shelf,
where you are and when you opened them, the highlights, bookmarks, and notes. It also
sends a copy of the app's settings with the model of the device.
Everything, also the names, is encrypted on the device first. The key is saved on
Drime, encrypted with a password that you choose and that isn't sent.

Drime can see the data of your account, your IP address, how many files there are,
their size, and their dates. You sign in in the browser, and the app doesn't see your
Drime password. It only has access to its own folder, and not to the rest of your
files. It reads your email address, or your name if there isn't one, to show it in the
settings, and keeps it on the device.

Drime is a service of DRIME SAS (France), which hosts the files in the European
Union. Its [privacy policy](https://drime.cloud/privacy-policy) applies.

### 3.3. Automatic backup

The app saves a copy of your notebooks in the file that you choose, on the
device or in a cloud. If it's a cloud, the app doesn't sign in to it: Android gives
the copy to its app, and its policy applies. Books aren't included.

If you choose a password, the notebooks and their names are encrypted on the device
first. Without one, that cloud can read them, except the protected notebooks.

Also, if the backups of Android are turned on, the system may include the data of the
app in them. That depends on your device and your account.

### 3.4. Artificial intelligence

It explains, translates, or summarizes a passage, works with formulas, and turns
handwriting into text. It needs your ChatGPT account or your own Gemini key. Each time
that you use it, the app sends an image of what you circled or selected, or of the
writing on the page if you turn all of it into text, and what you want to do with it. It doesn't send the rest of the notebook or the book.

- **ChatGPT**: OpenAI receives it. When you sign in, the app sends a random identifier
  of the installation, and receives and keeps your email address and the identifier of
  your account. The app asks OpenAI not to store the answers. Its
  [privacy policy](https://openai.com/policies/privacy-policy) applies, or
  [the one for Europe](https://openai.com/policies/eu-privacy-policy).
- **Gemini**: Google receives it. The
  [terms of the Gemini API](https://ai.google.dev/gemini-api/terms) apply, and they
  require you to be an adult. If your key doesn't have a paid plan, Google can use what
  is sent to improve its products, and people may review it. According to those terms,
  it doesn't if you're in the European Economic Area, Switzerland, or the United
  Kingdom.

Don't circle sensitive data, such as health data, or data about other people, if you
don't want that service to receive it. The AI can make mistakes, and its answers
aren't used to make decisions about you.

### 3.5. Voices and dictionaries

When you download them, the site that hosts them receives your IP address and which
file you ask for. The voices are on [Hugging Face](https://huggingface.co/privacy). The
dictionaries are there, on GitHub, and on the servers of
[FreeDict](https://freedict.org), whose list is downloaded when you open the screen to
add them. After that they work without a connection: neither the text of your books nor
the words that you look up leave the device.

## 4. What stays on your device?

The notebooks, with their images, PDFs, and recordings, the books, the settings, the
keys, and the latest failures are kept in the private folder of the app, which other
apps can't access. If you export or share something, it goes where you choose.

The app asks for these permissions:

- **Internet**: for the features in sections 2 and 3.
- **Microphone**: only while you record an audio note. The recording is saved with the
  notebook, and goes where the notebook goes.
- **Running in the background**: to read a book aloud with the screen off, and to wait
  while you sign in to ChatGPT or Drime.
- **Fingerprint**: to open the protected notebooks. Android checks it, and the app
  never gets it.

## 5. Who is the data shared with?

The data that the developer receives isn't sold or handed over, unless the law
requires it. [Sentry](https://sentry.io/privacy/) (Functional Software, Inc.) processes
the crash reports on behalf of the developer, and
[Cloudflare](https://www.cloudflare.com/privacypolicy/) (Cloudflare, Inc.) the F-Droid
downloads.

## 6. Are there international transfers?

The crash reports are stored in Germany. Sentry is a company from the United States
and could process data from there or from other countries. For that it relies on the
EU-U.S. Data Privacy Framework and on the standard contractual clauses of the European
Commission, as [its document about
transfers](https://sentry.io/astro-assets/trust/International-Data-Transfers-With-Sentry-2025-12-26.pdf)
explains.

Cloudflare is also a company from the United States, and delivers the downloads from
servers in many countries. It relies on the same safeguards, as [its page about the
GDPR](https://www.cloudflare.com/trust-hub/gdpr/) explains.

The services in section 3 may also process data outside the European Economic Area, such
as OpenAI, Google, Hugging Face, and GitHub, and so may Ko-fi, PayPal, and Stripe if you
leave a tip. Their policies explain it.

## 7. What are your rights?

You can ask for access to your data, for its rectification or erasure, for the
restriction of its processing, and for its portability, and you can object to processing
based on legitimate interest. You can also withdraw your consent at any time, which
doesn't affect what was done before.

Write to [hello@cpsaul.com](mailto:hello@cpsaul.com). It's free, and you'll get an
answer within one month. The crash reports have nothing that identifies you, so
finding one takes the model of the device and the time of the failure, and even then
it may not be possible to tell which one is yours.

If you think that your data isn't handled properly, you can complain to the
[Spanish Data Protection Agency](https://www.aepd.es/en) or to the authority of your
country.

For the data in a service of section 3, contact that service.

## 8. How do you delete your data?

- **On the device**: delete the notebooks and empty the trash, and delete the books.
  Uninstalling the app deletes everything.
- **On Nextcloud**: what you delete in the app is also deleted there the next time that
  it syncs, and an empty file stays to tell your other devices. To delete everything,
  delete the folders "Saber" and "Sapere" there.
- **On Drime**: what you delete in the app is also deleted on Drime the next time that
  it syncs. A small file stays there, with its name encrypted and without contents, to
  tell your other devices. When you disconnect the account, the app deletes your
  access details and asks Drime to remove the permission. The files that were already
  sent stay there until you delete them. If there was no connection, remove the
  permission on Drime too.
- **In a backup**: delete the file where you saved it.
- **ChatGPT**: sign out in the app. Your email address and the identifier of the account
  stay on the device until you clear the data of the app or uninstall it. What OpenAI
  has is managed in the settings of your account.
- **Gemini**: remove the key in the app, and delete it in Google AI Studio.
- **Crash reports**: they're deleted on their own after the time in section 2.1.

## 9. Is your data secure?

The connections with Sentry, OpenAI, Google, Drime, and the download sites are
encrypted. The keys, sessions, and passwords that the app has to remember are kept
encrypted with the keystore of Android. You can protect a notebook with a password, and
then it's kept encrypted. While you record audio in one of them, the recording is in the
private folder of the app without encryption, and it's encrypted when it ends.

No system is infallible. Lock the screen of your device, and keep your passwords safe:
the developer can't recover them.

## 10. Do you have to give data? And if you're a minor?

You don't have to. Without crash reports, the app works the same. Without the data that a
feature of section 3 needs, only that feature stops working.

To accept crash reports you have to be as old as the law of your country requires, which
in Spain is 14. If you're younger, your parent or guardian has to accept them. The
services in section 3 have their own minimum ages.

There are no automated decisions or profiling.

## 11. Links and changes

The app and this policy have links to other sites, which have their own policies. So does
the store that you install the app from.

If this policy changes, the date at the top will change. If a change affects the crash
reports that you've already accepted, the app will ask you again.
