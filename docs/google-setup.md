# Setting up Google for a Hearth instance

For instance admins. Each Hearth instance uses its own Google Cloud project; this is done once per instance. Afterwards every user can connect their own Google account from the Connections page.

Google renames and moves pages in its Cloud console from time to time, so follow the names below loosely.

## Before you start

- Hearth must be reachable at its public HTTPS address, and that address must be saved as the **Base URL** in Hearth's instance settings. Google sends people back to an address built from it, and the two must match exactly.
- `HEARTH_ENCRYPTION_KEY` must be set on the deployment. Hearth encrypts the Google client secret and every connected account's token with it.

## 1. Create a project and enable the Calendar API

1. Open the [Google Cloud console](https://console.cloud.google.com/) and create a project, for example "Hearth".
2. In **APIs & Services → Library**, find **Google Calendar API** and enable it.

## 2. Configure the consent screen

Open **Google Auth Platform** (also reachable as **APIs & Services → OAuth consent screen**). Its pages are listed in the left menu.

**Branding**

1. Enter an app name and your contact email.
2. **Application home page**: your Hearth address followed by `/about`, for example `https://hearth.example.org/about`. Hearth serves a plain page there, readable without sign-in, that explains what the app is and why it asks for calendar access. Do not use the bare address: it leads to the sign-in page, which Google rejects as a home page.
3. **Application privacy policy link**: your Hearth address followed by `/privacy`, for example `https://hearth.example.org/privacy`. Hearth serves its privacy policy there without sign-in.
4. Leave the terms of service link empty.
5. Under **Authorised domains**, add the registrable domain of your Hearth address, without `https://` or a subdomain. For `https://hearth.example.org`, enter `example.org`.
6. Do not upload a logo: with a logo, Google requires the app to go through verification once it is published.

Google will not let you publish the app until the app name, support email, home page and privacy policy link are filled in.

**Audience**

1. Choose the **External** user type, unless everyone who will use Hearth is in one Google Workspace organisation.
2. Click **Publish app** so the publishing status becomes **In production**.

Publishing matters. While the app is in **Testing**, only the test users listed on this page can connect, and Google ends every connection after 7 days, so everyone has to connect again each week.

You do not need to complete Google's verification for a family instance. Without it, people see a "Google hasn't verified this app" page when connecting and continue through **Advanced**, and Google limits the app to 100 users.

**Data Access**

1. Click **Add or remove scopes**.
2. Tick `https://www.googleapis.com/auth/calendar`, `openid` and `.../auth/userinfo.email`, and save. Hearth reads and writes events on the calendars of each connected account, and uses the email address to label the connection.

### Publishing versus verification

These are two different things, and a family instance needs only the first.

- **Publishing** (status "In production") lets any Google account connect and stops connections ending after 7 days. People see a "Google hasn't verified this app" page and continue through **Advanced**. Google limits an unverified app to 100 users.
- **Verification** removes that warning page. Google reviews the app: the home page domain must be verified as yours in Google Search Console, the home page and privacy policy must pass its checks, and because calendar access is a sensitive scope it also asks for a written justification and a demonstration video. If the console lists "Branding verification issues", they concern this review and do not stop a published app from working.

## 3. Create the OAuth client

1. Open **Clients** and create a client of type **Web application**.
2. Under **Authorised redirect URIs**, add your base URL followed by `/api/connections/google/callback`, for example:

   ```
   https://hearth.example.org/api/connections/google/callback
   ```

3. Copy the **client ID** and **client secret**. Google shows the secret only once, when the client is created.

## 4. Enter the details in Hearth

1. Sign in to Hearth as an instance admin and open **Instance**.
2. Check the **Base URL**, paste the **OAuth client ID** and **OAuth client secret**, and save.

The Connections page now offers **Connect a Google account** to every user.

## If something goes wrong

| What you see | Likely cause |
| --- | --- |
| Google shows "redirect_uri_mismatch" | The redirect URI in the Google client is not exactly the base URL plus `/api/connections/google/callback`. Check the scheme, the host, and that there is no trailing slash on the base URL. |
| Connections stop working after a week | The app is still in Testing. Publish it on the Audience page and have people connect again. |
| Google shows "Access blocked" or "has not completed the Google verification process" with no way to continue | The app is in Testing and this Google account is not a listed test user. Publish the app, or add the account as a test user. |
| "Google did not grant lasting access" | Google skipped the consent step. The person removes Hearth under their Google account's third-party connections and connects again. |
| A connection shows "Connect it again" | The person removed Hearth's access at Google, changed their password, or the access went unused for six months. Connecting again restores it; nothing copied is lost in the meantime. |
| Hearth does not start: "HEARTH_ENCRYPTION_KEY must be set" | Generate a key with `openssl rand -base64 32` and set it on the deployment. Keep it: if it changes, stored tokens cannot be read and everyone has to connect again. |
