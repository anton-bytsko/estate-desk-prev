import { randomBytes, randomUUID } from 'node:crypto';
import { mkdirSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { basename, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { execFileSync } from 'node:child_process';

const root = fileURLToPath(new URL('../', import.meta.url));
const command = process.argv[2];
const inputFile = process.argv[3] && resolve(process.argv[3]);
process.chdir(root);

function compose(args, input) {
  execFileSync('docker', ['compose', ...args], { input, stdio: ['pipe', 'inherit', 'inherit'] });
}

// После имени команды sh получает аргументы отдельно от текста программы.
function inDatabase(script, args = [], input) {
  compose(['exec', '-T', 'db', 'sh', '-ec', script, 'estate', ...args], input);
}

function createEnv() {
  let text = readFileSync('.env.example', 'utf8');
  for (const name of ['POSTGRES_PASSWORD', 'DB_PASSWORD', 'JWT_SECRET']) {
    const field = new RegExp('^' + name + '=\\r?$', 'm');
    if (!field.test(text)) throw new Error('В шаблоне отсутствует пустое поле ' + name);
    text = text.replace(field, name + '=' + randomBytes(32).toString('hex'));
  }
  writeFileSync('.env', text, { flag: 'wx', mode: 0o600 });
  console.log('Создан .env');
}

function backup() {
  mkdirSync('backups', { recursive: true });
  const name = 'estate-' + randomUUID() + '.dump';
  const inside = '/tmp/' + name;
  const local = resolve('backups', name);
  inDatabase('pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc -f "$1"', [inside]);
  inDatabase('pg_restore --list "$1" > /dev/null', [inside]);
  compose(['cp', 'db:' + inside, local + '.partial']);
  renameSync(local + '.partial', local);
  compose(['exec', '-T', 'db', 'rm', inside]);
  console.log('Копия сохранена: ' + local);
}

function restore() {
  if (!inputFile) throw new Error('Укажите путь к файлу .dump');
  const id = randomUUID().replaceAll('-', '');
  const database = 'estate_restore_' + id;
  const inside = '/tmp/' + id + '.dump';
  compose(['cp', inputFile, 'db:' + inside]);
  inDatabase('pg_restore --list "$1" > /dev/null', [inside]);
  inDatabase('createdb -U "$POSTGRES_USER" -T template0 "$1"', [database]);
  inDatabase('pg_restore -U "$POSTGRES_USER" --no-owner --single-transaction --exit-on-error -d "$1" "$2"', [database, inside]);
  // Ожидающие ссылки из снимка утрачивают силу до переключения на восстановленную базу.
  const clearLinks = 'UPDATE agents SET pending_email=NULL, verify_hash=NULL, verify_until=NULL, verify_after=NULL, reset_hash=NULL, reset_until=NULL;';
  const schema = readFileSync('db/schema.sql', 'utf8');
  inDatabase('psql -U "$POSTGRES_USER" -d "$1" -v ON_ERROR_STOP=1 -1', [database], schema + '\n' + clearLinks);
  compose(['exec', '-T', 'db', 'rm', inside]);
  console.log('Восстановлен ' + basename(inputFile));
  console.log('POSTGRES_DB=' + database);
  console.log('DB_URL=jdbc:postgresql://db:5432/' + database);
}

try {
  switch (command) {
    case 'env': createEnv(); break;
    case 'backup': backup(); break;
    case 'restore': restore(); break;
    case 'upgrade':
      inDatabase('psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -1', [], readFileSync('db/schema.sql'));
      break;
    default: throw new Error('Команды: env, backup, restore <путь к дампу>, upgrade');
  }
} catch (error) {
  console.error(error.message);
  process.exitCode = 1;
}
