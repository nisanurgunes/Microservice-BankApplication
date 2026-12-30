// Banka servislerine sahte trafik. Calistirmak icin: load-tests/calistir.ps1
import http from 'k6/http';
import { check, fail, sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://host.docker.internal:8072'; // gateway
const SENARYO = __ENV.SENARYO || 'normal';
// API hesap kimligini donmuyor, bu yuzden calistir.ps1 kimlikleri veritabanindan okuyup veriyor.
const HESAPLAR = (__ENV.HESAPLAR || '').split(',').filter((id) => id);

const senaryolar = {
  // Olcum icin 20 musteri acar
  hazirlik: { executor: 'shared-iterations', vus: 2, iterations: 20, exec: 'yeniMusteri' },
  // Siradan bir gun: 10 kisi
  normal: {
    executor: 'ramping-vus',
    startVUs: 0,
    stages: [
      { duration: '10s', target: 10 },
      { duration: '40s', target: 10 },
      { duration: '5s', target: 0 },
    ],
  },
  // Ani yogunluk: 10 kisiden 150 kisiye, sonra tekrar 10'a
  yogun: {
    executor: 'ramping-vus',
    startVUs: 0,
    stages: [
      { duration: '10s', target: 10 },
      { duration: '5s', target: 150 },
      { duration: '30s', target: 150 },
      { duration: '5s', target: 10 },
      { duration: '10s', target: 10 },
      { duration: '2s', target: 0 },
    ],
  },
};

export const options = {
  scenarios: { [SENARYO]: senaryolar[SENARYO] },
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
  thresholds: {
    http_req_failed: ['rate<0.01'], // isteklerin %1'inden azi hata versin
    'http_req_duration{islem:detay}': ['p(95)<500'], // detaylarin %95'i 500 ms altinda olsun
    'http_req_duration{islem:musteri}': ['p(95)<1000'],
  },
};

const kartSuresi = new Trend('kart_acilma_suresi', true);
const kartGelmedi = new Counter('kart_gelmedi');

// Kart henuz acilmamisken 404 beklenen bir cevap, hata sayilmasin
const kartBekleniyor = http.expectedStatuses(200, 404);

// Test baslamadan bir kez giris yapilir; token butun sanal kullanicilara gecer.
export function setup() {
  const giris = http.post(
    `${BASE}/auth/token`,
    JSON.stringify({ username: __ENV.KULLANICI, password: __ENV.SIFRE }),
    { headers: { 'Content-Type': 'application/json' }, tags: { islem: 'giris', name: 'giris' } },
  );
  if (giris.status !== 200) fail(`Giris yapilamadi (${giris.status}). Kullanici adi ve sifreyi kontrol et.`);
  return { Authorization: `Bearer ${giris.json('accessToken')}` };
}

export default function (yetki) {
  // Her 10 islemden biri yeni kayit, gerisi goruntuleme
  if (HESAPLAR.length === 0 || Math.random() < 0.1) {
    yeniMusteri(yetki);
  } else {
    const id = HESAPLAR[Math.floor(Math.random() * HESAPLAR.length)];
    const res = http.get(`${BASE}/accounts/customer-details?accountsId=${id}`, {
      headers: yetki,
      tags: { islem: 'detay', name: 'musteri-detayi' },
    });
    check(res, { 'detay geldi': (r) => r.status === 200 });
  }
  sleep(1); // gercek kullanici gibi duraksa
}

export function yeniMusteri(yetki) {
  const telefon = '5' + String(Math.floor(Math.random() * 1e9)).padStart(9, '0');
  const kayit = http.post(
    `${BASE}/accounts/create`,
    JSON.stringify({
      customerName: 'Yuk Testi',
      customerEmail: 'yuk@example.com',
      customerMobileNumber: telefon,
    }),
    { headers: { ...yetki, 'Content-Type': 'application/json' }, tags: { islem: 'musteri', name: 'musteri-ac' } },
  );
  if (!check(kayit, { 'musteri acildi': (r) => r.status === 201 })) return;
  const baslangic = Date.now();

  const kredi = http.post(`${BASE}/loans/create?mobileNumber=${telefon}`, null, {
    headers: yetki,
    tags: { islem: 'kredi', name: 'kredi-ac' },
  });
  check(kredi, { 'kredi acildi': (r) => r.status === 201 });

  // Karti biz acmiyoruz: accounts Kafka'ya olay yaziyor, cards onu okuyup aciyor.
  while (Date.now() - baslangic < 10000) {
    const kart = http.get(`${BASE}/cards/fetch?mobileNumber=${telefon}`, {
      headers: yetki,
      responseCallback: kartBekleniyor,
      tags: { islem: 'kart', name: 'kart-sorgula' },
    });
    if (kart.status === 200) {
      kartSuresi.add(Date.now() - baslangic);
      return;
    }
    sleep(0.2);
  }
  kartGelmedi.add(1);
}
