import React, { useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter, Link, NavLink, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { api, getToken, setToken } from './api';
import { useLoad, LoadState } from './ui';
import { AuthPage, Profile, CodeNotice, EmailPage } from './Accounts';
import { Dashboard, RecordsPage } from './Workspace';
import './style.css';

function MenuIcon({ name }) {
  return <svg className="menu-icon" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
    <use href={`/menu-icons.svg#${name}`}/>
  </svg>;
}

function Menu() {
  const [open, setOpen] = useState(false);
  const location = useLocation();
  useEffect(() => { setOpen(false); }, [location.pathname]);
  useEffect(() => {
    function escape(event) { if (event.key === 'Escape') setOpen(false); }
    window.addEventListener('keydown', escape);
    return () => window.removeEventListener('keydown', escape);
  }, []);
  const close = () => setOpen(false);
  return <header><div className="bar">
    <button className="menu" aria-label="Меню" aria-expanded={open} aria-controls="sections"
      onClick={() => setOpen(!open)}>{open ? '×' : '☰'}</button>
    <Link className="brand" to="/" onClick={close}><picture><source media="(max-width: 690px)" srcSet="/buro-monogram.svg"/><img className="header-logo" src="/buro-wordmark.svg" alt="Бюро"/></picture></Link>
    {open && <button className="shade" onClick={close} aria-label="Закрыть меню" />}
    <nav id="sections" aria-label="Разделы" className={open ? 'shown' : ''}>
      <NavLink to="/" end onClick={close}><MenuIcon name="home"/>Главная</NavLink>
      <NavLink to="/properties" onClick={close}><MenuIcon name="properties"/>Объекты</NavLink>
      <NavLink to="/deals" onClick={close}><MenuIcon name="deals"/>Сделки</NavLink>
    </nav>
    <Link className="profile-link" to="/profile" onClick={close} aria-label="Личный кабинет" title="Личный кабинет">
      <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" aria-hidden="true">
        <circle cx="12" cy="8" r="3.5"/><path d="M4.5 21a7.5 7.5 0 0 1 15 0"/>
      </svg>
    </Link>
  </div></header>;
}

const loadProfile = () => api('/auth/me');

function PrivatePages() {
  const state = useLoad(loadProfile);
  if (!state.data) return <LoadState state={state}/>;
  return <Routes>
    <Route path="/" element={<Dashboard agent={state.data}/>} />
    <Route path="/properties" element={<RecordsPage key="properties" type="properties"/>} />
    <Route path="/deals" element={<RecordsPage key="deals" type="deals"/>} />
    <Route path="/profile" element={<Profile agent={state.data}/>} />
    <Route path="*" element={<Navigate to="/" replace/>} />
  </Routes>;
}

function App() {
  const [token, setCurrent] = useState(getToken);
  const [note, setNote] = useState(null);
  function login(session) {
    setNote(session.recoveryCode ? { token: session.token, code: session.recoveryCode } : null);
    setToken(session.token);
  }
  useEffect(() => {
    const sync = () => {
      const current = getToken();
      setCurrent(current);
      setNote(previous => previous?.token === current ? previous : null);
    };
    window.addEventListener('estate-session', sync);
    window.addEventListener('storage', sync);
    return () => {
      window.removeEventListener('estate-session', sync);
      window.removeEventListener('storage', sync);
    };
  }, []);
  function guest(mode) {
    if (token) return <Navigate to="/" replace/>;
    return <AuthPage key={mode} mode={mode} onLogin={login}/>;
  }
  return <Routes>
    <Route path="/login" element={guest('login')}/>
    <Route path="/registration" element={guest('register')}/>
    <Route path="/recovery" element={<EmailPage key="request" mode="request"/>}/>
    <Route path="/recovery/code" element={guest('recover')}/>
    <Route path="/email/verify" element={<EmailPage key="verify" mode="verify" session={token} onLogin={login}/>}/>
    <Route path="/email/reset" element={<EmailPage key="reset" mode="reset"/>}/>
    <Route path="*" element={token ? <>
      <Menu/>
      <main>
        {note?.token === token && <CodeNotice code={note.code} onDismiss={() => setNote(null)}/>}
        <PrivatePages key={token}/>
      </main>
    </> : <Navigate to="/login" replace/>}/>
  </Routes>;
}

createRoot(document.getElementById('root')).render(<BrowserRouter><App/></BrowserRouter>);
