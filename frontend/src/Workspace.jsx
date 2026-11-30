import React, { useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from './api';
import { LoadState, useLoad, money, Field, required } from './ui';


const loadMetrics = () => api('/metrics');
const loadProperties = async () => ({ rows: await api('/properties') });
const loadDeals = async () => {
  const [rows, properties] = await Promise.all([api('/deals'), api('/properties')]);
  return { rows, properties };
};

export function Dashboard({ agent }) {
  const state = useLoad(loadMetrics);
  const m = state.data;
  return <><h1>Добро пожаловать, {agent.fullName}</h1><h2>Общие метрики</h2>
    {m ? <><div className="metrics">
      {Object.entries({ 'Количество объектов': m.properties, 'Количество сделок': m.deals,
        'Сумма комиссий': money(m.commission), 'Сделки за текущий месяц': m.monthDeals }).map(([label, value]) =>
        <div className="panel metric" key={label}><span>{label}</span><strong>{value}</strong></div>)}
    </div>{!m.properties && <p className="empty">Начните с адреса клиента. <Link to="/properties">Добавить первый объект</Link></p>}</>
    : <LoadState state={state}/>}</>;
}

export function RecordsPage({ type }) {
  const deal = type === 'deals';
  const state = useLoad(deal ? loadDeals : loadProperties);
  const [editor, setEditor] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  function open(row) { setError(''); setMessage(''); setEditor(row); }
  async function remove(row) {
    if (!window.confirm('Удалить ' + (deal ? 'сделку' : 'объект') + ' #' + row.id + '?')) return;
    setBusy(true); setError(''); setMessage('');
    try {
      await api('/' + type + '/' + row.id, { method: 'DELETE' });
      setMessage('Запись удалена.'); state.reload();
    } catch (e) { setError(e.message); } finally { setBusy(false); }
  }
  const data = state.data;
  const canCreate = data && (!deal || data.properties.length > 0);
  return <><div className="heading"><h1>{deal ? 'Сделки' : 'Объекты'}</h1>
    {!editor && <button className="primary" disabled={!canCreate || busy} onClick={() => open({})}>
      {deal ? 'Добавить сделку' : 'Добавить объект'}</button>}</div>
    {error && <p role="alert">{error}</p>}{message && <p role="status">{message}</p>}
    {!data ? <LoadState state={state}/> : <>
      {editor && <RecordForm key={editor.id ?? 'new'} deal={deal} initial={editor.id ? editor : null}
        properties={data.properties ?? []} onClose={() => setEditor(null)}
        onSaved={() => { setEditor(null); setMessage('Запись сохранена.'); state.reload(); }}/>}
      {!data.rows.length && <div className="empty">{deal ? 'Сделок пока нет.' : 'Объектов пока нет.'}
        {deal && !data.properties.length && <> Сначала <Link to="/properties">создайте объект</Link>.</>}</div>}
      <div className="cards">{data.rows.map(row => <article className="panel record" key={row.id}>
        <div className="record-head"><span className="id">#{row.id}</span><h2>{deal ? 'Сделка от ' + row.dealDate : row.address}</h2></div>
        <dl>{deal && <><dt>Объект</dt><dd>#{row.propertyId} · {data.properties.find(p => p.id === row.propertyId)?.address}</dd>
          <dt>Сумма комиссии</dt><dd>{money(row.commissionAmount)}</dd></>}
          <dt>ФИО клиента</dt><dd>{row.clientFullName}</dd><dt>Телефон клиента</dt><dd>{row.clientPhone}</dd>
          <dt>Комментарий</dt><dd>{row.comment || 'Без комментария'}</dd></dl>
        <div className="actions"><button disabled={busy || !!editor} onClick={() => open(row)}>Редактировать</button>
          <button className="danger" disabled={busy || !!editor} onClick={() => remove(row)}>Удалить</button></div>
      </article>)}</div></>}
  </>;
}

function RecordForm({ deal, initial, properties, onSaved, onClose }) {
  const [form, setForm] = useState(() => ({
    address: '', propertyId: '', dealDate: '', commissionAmount: '',
    clientFullName: '', clientPhone: '', ...initial, comment: initial?.comment ?? ''
  }));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const bind = name => ({ name, value: form[name], onChange: (key, value) => setForm(f => ({ ...f, [key]: value })) });
  async function submit(event) {
    event.preventDefault();
    setError(''); setBusy(true);
    try {
      const body = { clientFullName: required(form.clientFullName, 'ФИО клиента', 200),
        clientPhone: required(form.clientPhone, 'Телефон клиента', 30),
        comment: form.comment === '' ? null : required(form.comment, 'Комментарий', 2000) };
      if (deal) {
        const amount = String(form.commissionAmount).trim().replace(',', '.');
        if (!/^\d{1,10}([.]\d{1,2})?$/.test(amount)) throw new Error('Комиссия — от 0 до 9999999999,99, до двух знаков после запятой.');
        if (!properties.some(p => String(p.id) === String(form.propertyId))) throw new Error('Выберите свой объект.');
        if (!/^\d{4}-\d{2}-\d{2}$/.test(form.dealDate) || form.dealDate.startsWith('0000'))
          throw new Error('Укажите дату в формате ГГГГ-ММ-ДД.');
        Object.assign(body, { propertyId: Number(form.propertyId), dealDate: form.dealDate, commissionAmount: amount });
      } else body.address = required(form.address, 'Адрес', 255);
      const path = deal ? '/deals' : '/properties';
      await api(initial ? path + '/' + initial.id : path, { method: initial ? 'PUT' : 'POST', body });
      onSaved();
    } catch (e) { setError(e.message); } finally { setBusy(false); }
  }
  return <form className="panel form editor" onSubmit={submit}>
    <h2>{initial ? 'Редактирование #' + initial.id : deal ? 'Новая сделка' : 'Новый объект'}</h2>
    {deal ? <>
      <Field label="Объект" {...bind('propertyId')} required>
        <option value="">Выберите объект</option>{properties.map(p =>
          <option key={p.id} value={p.id}>#{p.id} · {p.address}</option>)}
      </Field>
      <div className="pair"><Field label="Дата сделки" {...bind('dealDate')} type="date" min="0001-01-01" max="9999-12-31" required/>
        <Field label="Сумма комиссии" {...bind('commissionAmount')} inputMode="decimal" required maxLength={13}/></div>
    </> : <Field label="Адрес объекта" {...bind('address')} required maxLength={255}/>}
    <div className="pair"><Field label="ФИО клиента" {...bind('clientFullName')} required maxLength={200}/>
      <Field label="Телефон клиента" {...bind('clientPhone')} type="tel" required maxLength={30}/></div>
    <Field label="Комментарий (необязательно)" {...bind('comment')} multiline maxLength={2000}/>
    {error && <p role="alert">{error}</p>}
    <div className="actions"><button className="primary" disabled={busy}>{busy ? 'Сохранение…' : 'Сохранить'}</button>
      <button type="button" onClick={onClose} disabled={busy}>Отмена</button></div>
  </form>;
}
