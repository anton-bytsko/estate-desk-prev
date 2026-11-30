const TOKEN = 'estate.access';

export function getToken() {
  return localStorage.getItem(TOKEN);
}

export function setToken(value) {
  if (value) localStorage.setItem(TOKEN, value);
  else localStorage.removeItem(TOKEN);
  window.dispatchEvent(new Event('estate-session'));
}

export async function api(path, { method = 'GET', body, anonymous = false } = {}) {
  const token = anonymous ? null : getToken();
  const headers = { Accept: 'application/json, application/problem+json' };
  if (token) headers.Authorization = 'Bearer ' + token;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  let response;
  try {
    response = await fetch('/api' + path, { method, headers, body: JSON.stringify(body) });
  } catch {
    throw new Error('Сервер недоступен. Проверьте соединение и повторите запрос.');
  }
  if (!response.ok) {
    const error = await response.json().catch(() => ({}));
    if (response.status === 401 && token && token === getToken()) setToken(null);
    throw new Error(error.detail || 'Не удалось выполнить запрос. Код ' + response.status);
  }
  const text = await response.text();
  return text ? JSON.parse(text) : null;
}
