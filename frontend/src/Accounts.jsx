import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, setToken } from './api';
import { Field, checkPassword, required } from './ui';

export function CodeNotice({ code, onDismiss }) {
  return <section className="panel form code-note" aria-label="Резервный код">
    <h2>Сохраните резервный код</h2>
    <p>Он понадобится, если вы забудете пароль. Сохраните его в менеджере паролей.</p>
    <label className="field">Ваш резервный код
      <input readOnly value={code} onFocus={event => event.target.select()}/>
    </label>
    {onDismiss && <button type="button" onClick={onDismiss}>Код сохранён</button>}
  </section>;
}

const pages = {
  login: { title: 'Вход в Бюро', action: 'Войти', passwordLabel: 'Пароль' },
  register: { title: 'Регистрация', action: 'Создать кабинет', passwordLabel: 'Пароль (от 8 символов)' },
  recover: { title: 'Восстановление пароля', action: 'Установить новый пароль', passwordLabel: 'Новый пароль' }
};

export function AuthPage({ mode, onLogin, hint }) {
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [replacement, setReplacement] = useState('');
  const register = mode === 'register';
  const recover = mode === 'recover';

  async function submit(event) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setBusy(true);
    setError('');
    try {
      const login = required(form.get('login'), 'Логин', 50);
      const payload = { login };
      if (register) {
        if (!/^[A-Za-z0-9_]{3,50}$/.test(login)) throw new Error('Логин — от 3 до 50 латинских букв, цифр или _.');
        payload.fullName = required(form.get('fullName'), 'ФИО', 200);
        payload.phone = required(form.get('phone'), 'Телефон', 30);
        payload.email = form.get('email').trim() || null;
      }
      const password = form.get('password');
      if (register || recover) {
        payload.confirmPassword = form.get('confirmPassword');
        checkPassword(password, payload.confirmPassword);
      }
      if (recover) {
        payload.newPassword = password;
        payload.recoveryCode = form.get('recoveryCode').trim();
        if (!/^[A-Za-z0-9_-]{32}$/.test(payload.recoveryCode)) throw new Error('Проверьте резервный код из 32 символов.');
      } else {
        if (!password.trim()) throw new Error('Введите пароль.');
        payload.password = password;
      }
      const result = await api('/auth/' + mode, { method: 'POST', body: payload, anonymous: true });
      if (recover) setReplacement(result.recoveryCode);
      else onLogin(result);
    } catch (error) {
      setError(error.message);
    } finally {
      setBusy(false);
    }
  }

  return <main className="auth-screen"><section className="auth-card">
    <img className="wordmark" src="/buro-wordmark.svg" alt="Бюро"/>
    {replacement ? <>
      <h1>Пароль изменён</h1>
      <CodeNotice code={replacement}/>
      <Link to="/login">Перейти ко входу</Link>
    </> : <>
      <h1>{pages[mode].title}</h1>
      {hint && <p>{hint}</p>}
      <form className="form" onSubmit={submit}>
        <Field name="login" label="Логин" autoComplete="username" maxLength={50} required/>
        {register && <>
          <Field name="fullName" label="ФИО агента" autoComplete="name" maxLength={200} required/>
          <Field name="email" label="Email для восстановления (по желанию)" type="email" autoComplete="email" maxLength={254}/>
          <Field name="phone" label="Телефон агента" type="tel" autoComplete="tel" maxLength={30} required/>
        </>}
        {recover && <Field name="recoveryCode" label="Резервный код" autoComplete="off" maxLength={64} required/>}
        <Field name="password" type="password" label={pages[mode].passwordLabel}
          minLength={mode === 'login' ? 1 : 8} maxLength={200} autoComplete={mode === 'login' ? 'current-password' : 'new-password'} required/>
        {mode !== 'login' && <Field name="confirmPassword" label="Повторите пароль" type="password" autoComplete="new-password" maxLength={200} required/>}
        {error && <p role="alert">{error}</p>}
        <button className="primary" disabled={busy}>{busy ? 'Отправка…' : pages[mode].action}</button>
      </form>
      <div className="account-links">
        {mode !== 'login' && <Link to="/login">Войти</Link>}
        {!register && <Link to="/registration">Зарегистрироваться</Link>}
        {!recover && <Link to="/recovery">Восстановить пароль</Link>}
      </div>
    </>}
  </section></main>;
}

export function Profile({ agent }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [code, setCode] = useState('');

  async function submit(event) {
    event.preventDefault();
    const element = event.currentTarget;
    const form = new FormData(element);
    const oldPassword = form.get('oldPassword');
    setError('');
    setMessage('');
    setBusy(true);
    try {
      if (!oldPassword.trim()) throw new Error('Введите текущий пароль.');
      if (element.name === 'password') {
        const newPassword = form.get('newPassword');
        const confirmPassword = form.get('confirmPassword');
        checkPassword(newPassword, confirmPassword);
        await api('/auth/password', { method: 'PUT', body: { oldPassword, newPassword, confirmPassword } });
        setMessage('Пароль изменён.');
      } else if (element.name === 'email') {
        await api('/auth/email/bind', { method: 'POST',
          body: { email: form.get('email').trim(), password: oldPassword } });
        setMessage('Подтвердите адрес по ссылке из письма.');
      } else {
        const result = await api('/auth/recovery-code', { method: 'POST', body: { password: oldPassword } });
        setCode(result.recoveryCode);
      }
      element.reset();
    } catch (error) {
      setError(error.message);
    } finally {
      setBusy(false);
    }
  }
  return <>
    <div className="heading"><h1>Личный кабинет</h1><button onClick={() => setToken(null)}>Выйти</button></div>
    <div className="columns">
      <section className="panel"><h2>Данные агента</h2><dl>
        <dt>ID агента</dt><dd>{agent.id}</dd><dt>Логин</dt><dd>{agent.login}</dd>
        <dt>Подтверждённый email</dt><dd>{agent.email || 'Не указан'}</dd>
        <dt>ФИО агента</dt><dd>{agent.fullName}</dd><dt>Телефон агента</dt><dd>{agent.phone}</dd>
      </dl></section>
      <div className="form">
        <form name="password" className="panel form" onSubmit={submit}><h2>Смена пароля</h2>
          <Field label="Текущий пароль" name="oldPassword" type="password" required maxLength={200} autoComplete="current-password"/>
          <Field label="Новый пароль" name="newPassword" type="password" required minLength={8} maxLength={200} autoComplete="new-password"/>
          <Field label="Повторите новый пароль" name="confirmPassword" type="password" required maxLength={200} autoComplete="new-password"/>
          <button className="primary" disabled={busy}>Изменить пароль</button>
        </form>
        <form name="email" className="panel form" onSubmit={submit}>
          <h2>Почта для восстановления</h2>
          <Field name="email" label="Адрес почты" type="email" autoComplete="email" required maxLength={254}/>
          <Field name="oldPassword" label="Пароль для привязки почты" type="password" autoComplete="current-password" required maxLength={200}/>
          <button disabled={busy}>Прислать ссылку подтверждения</button>
        </form>
        <form name="code" className="panel form" onSubmit={submit}><h2>Резервный код</h2>
          <p>Новый код заменит предыдущий. Для выпуска подтвердите текущий пароль.</p>
          <Field label="Пароль для выпуска кода" name="oldPassword" type="password" required maxLength={200} autoComplete="current-password"/>
          <button disabled={busy}>Выпустить новый код</button>
        </form>
        {code && <CodeNotice code={code} onDismiss={() => setCode('')}/>}
        {error && <p role="alert">{error}</p>}
        {message && <p role="status">{message}</p>}
      </div>
    </div>
  </>;
}

export function EmailPage({ mode, session, onLogin }) {
  const [token, setLink] = useState(() => window.location.hash.slice(1));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [code, setCode] = useState('');
  const verify = mode === 'verify';
  const request = mode === 'request';

  useEffect(() => {
    function readLink() {
      if (!window.location.hash) return;
      setLink(window.location.hash.slice(1));
      setMessage('');
      setError('');
      setCode('');
      window.history.replaceState(window.history.state, '', window.location.pathname);
    }
    readLink();
    window.addEventListener('hashchange', readLink);
    return () => window.removeEventListener('hashchange', readLink);
  }, []);

  async function submit(event) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setBusy(true);
    setError('');
    try {
      let body = { token };
      if (request) body = { email: form.get('email').trim() };
      if (mode === 'reset') {
        body.newPassword = form.get('newPassword');
        body.confirmPassword = form.get('confirmPassword');
        checkPassword(body.newPassword, body.confirmPassword);
      }
      const result = await api('/auth/email/' + mode, { method: 'POST', body, anonymous: !verify });
      if (request) setMessage('Если к адресу привязан кабинет, письмо придёт со ссылкой.');
      if (verify) setMessage('Адрес подтверждён.');
      if (mode === 'reset') {
        setCode(result.recoveryCode);
        setToken(null);
        setMessage('Пароль изменён. Сохраните новый резервный код.');
      }
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  }

  if (verify && !session) return <AuthPage mode="login" onLogin={onLogin}
    hint="Войдите в кабинет, для которого вы подтверждаете почту."/>;
  const title = request ? 'Восстановление по почте' : verify ? 'Подтверждение почты' : 'Новый пароль';
  const validLink = request || /^[A-Za-z0-9_-]{32}$/.test(token);
  return <main className="auth-screen"><section className="auth-card">
    <img className="wordmark" src="/buro-wordmark.svg" alt="Бюро"/>
    <h1>{title}</h1>
    {message && <p role="status">{message}</p>}
    {code && <CodeNotice code={code}/>}
    {!message && !validLink && <p role="alert">Откройте полную ссылку из письма.</p>}
    {!message && validLink && <form className="form" onSubmit={submit}>
      {request && <Field name="email" label="Подтверждённый email" type="email" required maxLength={254} autoComplete="email"/>}
      {mode === 'reset' && <>
        <Field name="newPassword" label="Новый пароль" type="password" required minLength={8} maxLength={200} autoComplete="new-password"/>
        <Field name="confirmPassword" label="Повторите пароль" type="password" required maxLength={200} autoComplete="new-password"/>
      </>}
      {error && <p role="alert">{error}</p>}
      <button className="primary" disabled={busy}>
        {request ? 'Прислать ссылку' : verify ? 'Подтвердить адрес' : 'Сохранить пароль'}
      </button>
    </form>}
    <div className="account-links">
      <Link to={verify && session ? '/profile' : '/login'}>{verify && session ? 'В профиль' : 'Войти'}</Link>
      <Link to="/recovery/code">Использовать резервный код</Link>
    </div>
  </section></main>;
}
