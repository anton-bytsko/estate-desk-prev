import React, { useEffect, useId, useState } from 'react';

export function useLoad(loader) {
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState({});

  useEffect(() => {
    let active = true;
    async function load() {
      try {
        const data = await loader();
        if (active) setState({ data });
      } catch (error) {
        if (active) setState({ error: error.message });
      }
    }
    load();
    return () => { active = false; };
  }, [loader, attempt]);

  function reload() {
    setState({});
    setAttempt(previous => previous + 1);
  }
  return { ...state, reload };
}

export function LoadState({ state }) {
  return state.error
    ? <div role="alert" className="panel"><p>{state.error}</p><button onClick={state.reload}>Повторить</button></div>
    : <p role="status" className="muted">Загрузка…</p>;
}

export function Field({ label, name, value, onChange, multiline, children, ...props }) {
  const id = useId();
  const control = { id, name, ...props };
  if (onChange) {
    control.value = value;
    control.onChange = event => onChange(name, event.target.value);
  }
  let field = <input {...control}/>;
  if (multiline) field = <textarea {...control} rows="3"/>;
  if (children) field = <select {...control}>{children}</select>;
  return <div className="field"><label htmlFor={id}>{label}</label>{field}</div>;
}

export function required(value, label, max) {
  const text = value.trim();
  if (!text || text.length > max) throw new Error(label + ' — введите от 1 до ' + max + ' символов.');
  return text;
}

export function checkPassword(password, confirmation) {
  if (!password.trim() || password.length < 8 || password.length > 200)
    throw new Error('Пароль должен содержать от 8 до 200 символов.');
  if (password !== confirmation) throw new Error('Подтверждение пароля не совпадает.');
}

export const money = value => new Intl.NumberFormat('ru-RU', {
  minimumFractionDigits: 2, maximumFractionDigits: 2
}).format(value);
