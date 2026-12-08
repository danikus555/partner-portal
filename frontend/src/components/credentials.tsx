import { useState } from 'react'
import type { AccountSchemas } from '../api/client'
import { t } from '../i18n'

type Issued = AccountSchemas['InitialPassword']

async function copy(text: string) {
  try {
    await navigator.clipboard.writeText(text)
  } catch {
    // no clipboard (http or an old browser): the text stays visible for copying by hand
  }
}

/**
 * Shows a one-time password once. It lives only in this component's state: closing the panel or
 * leaving the page drops it, and the portal cannot show it again (issue a new one instead).
 */
export function InitialPasswordPanel({ issued, onClose }: { issued: Issued; onClose: () => void }) {
  const [visible, setVisible] = useState(false)
  return (
    <div className="credentials" role="region" aria-label={t('One-time password')}>
      <h3>{t('One-time password for {account}', { account: issued.accountName })}</h3>
      <p>{t('Shown only now and not stored anywhere. Give the account name and the password to the person over two different channels, e.g. the account name by e-mail and the password by phone or SMS. Never send both in one e-mail.')}</p>
      <dl className="facts">
        <dt>{t('Account name')}</dt>
        <dd><code>{issued.accountName}</code> <button type="button" className="link" onClick={() => void copy(issued.accountName)}>{t('Copy')}</button></dd>
        <dt>{t('Password')}</dt>
        <dd>
          <code className="secret" aria-live="polite">{visible ? issued.password : '•'.repeat(issued.password.length)}</code>{' '}
          <button type="button" className="link" onClick={() => setVisible(!visible)}>{visible ? t('Hide') : t('Show')}</button>{' '}
          <button type="button" className="link" onClick={() => void copy(issued.password)}>{t('Copy')}</button>
        </dd>
        {issued.loginCheckUrl && (
          <>
            <dt>{t('Check the login')}</dt>
            <dd><a href={issued.loginCheckUrl} target="_blank" rel="noopener noreferrer">{issued.loginCheckUrl}</a></dd>
          </>
        )}
      </dl>
      <p className="muted">{t('At the first sign-in the person must choose a new password; this one then stops working.')}</p>
      <button type="button" onClick={onClose}>{t('Done, hide the password')}</button>
    </div>
  )
}
