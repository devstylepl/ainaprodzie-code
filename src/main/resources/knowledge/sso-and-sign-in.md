---
id: sso-and-sign-in
title: Single sign-on and signing in
collection: Product documentation
visibility: PUBLIC
updated: 2026-09-22
---
Taskline members sign in with an email and a password, or through single sign-on (SSO) with the organization's identity provider. Workspace owners and admins manage both under Settings > Security.

## Setting up SAML single sign-on

SAML SSO is available on the Business and Enterprise plans. Taskline works with Okta, Microsoft Entra ID (Azure AD), Google Workspace, ADFS and any identity provider that speaks SAML 2.0.

1. In your identity provider, create a SAML application for Taskline. Use the Assertion Consumer Service URL and the Entity ID shown under Settings > Security > Single sign-on.
2. Upload your identity provider's metadata file, or paste its sign-in URL and signing certificate.
3. Test the connection with your own account before you turn on "Require SSO for all members".

Keep at least one workspace owner with a password, so someone can still sign in if the identity provider fails.

## "Invalid SAML response" errors

The error page names the reason after the colon.

- **Signature validation failed** almost always means that the signing certificate in your identity provider was renewed or has expired, and Taskline still holds the old one. Upload the current certificate under Settings > Security > Single sign-on. Okta and Entra ID can email you before a certificate expires.
- **Assertion not yet valid** or **assertion expired** means that the clocks of your identity provider and Taskline disagree. Since release 4.11.2 Taskline accepts up to 3 minutes of clock skew. Synchronise your identity provider's server clock with NTP.

## Password rules

A password has at least 12 characters and is checked against a list of passwords known from public breaches. Taskline does not force periodic password changes. Stricter rules, such as longer passwords or expiry, are possible only through SSO, where your identity provider applies its own policy.

## Two-factor authentication

Every member can turn on two-factor authentication (2FA) with an authenticator app under Profile > Security. A workspace owner can require it for everyone under Settings > Security > Require two-factor authentication: members without 2FA are asked to set it up at their next sign-in.

A member who lost their phone cannot reset 2FA themselves. Support resets it after a workspace owner confirms the request in a ticket.

## Automatic provisioning with SCIM

On the Business and Enterprise plans, SCIM 2.0 lets your identity provider create, update and deactivate Taskline members automatically. Generate a SCIM token under Settings > Security > Provisioning and enter it, with the SCIM base URL shown there, in Okta or Microsoft Entra ID. A member deactivated by SCIM loses access at once; their tasks stay assigned to them until someone reassigns them.
