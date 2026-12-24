CREATE TABLE provinces (
    code    VARCHAR(4) PRIMARY KEY,
    name_en VARCHAR(60) NOT NULL,
    name_km VARCHAR(60) NOT NULL,
    lat     DOUBLE PRECISION NOT NULL,
    lon     DOUBLE PRECISION NOT NULL
);

INSERT INTO provinces (code, name_en, name_km, lat, lon) VALUES
    ('12',  'Phnom Penh',         'ភ្នំពេញ',       11.5564, 104.9282),
    ('1', 'Banteay Meanchey',   'បន្ទាយមានជ័យ',  13.5867, 102.9731),
    ('2', 'Battambang',         'បាត់ដំបង',      13.0957, 103.2022),
    ('3', 'Kampong Cham',       'កំពង់ចាម',      11.9934, 105.4635),
    ('4', 'Kampong Chhnang',    'កំពង់ឆ្នាំង',   12.2500, 104.6667),
    ('5', 'Kampong Speu',       'កំពង់ស្ពឺ',     11.4533, 104.5200),
    ('6', 'Kampong Thom',       'កំពង់ធំ',       12.7110, 104.8887),
    ('7',  'Kampot',             'កំពត',          10.6104, 104.1815),
    ('8',  'Kandal',             'កណ្ដាល',        11.4833, 104.9500),
    ('9',  'Koh Kong',           'កោះកុង',        11.6153, 102.9840),
    ('23', 'Kep',                'កែប',           10.4829, 104.3167),
    ('10',  'Kratie',             'ក្រចេះ',        12.4881, 106.0188),
    ('11',  'Mondulkiri',         'មណ្ឌលគិរី',     12.4559, 107.1881),
    ('22',  'Oddar Meanchey',     'ឧត្តរមានជ័យ',   14.1819, 103.5175),
    ('24',  'Pailin',             'ប៉ៃលិន',        12.8489, 102.6093),
    ('18',  'Preah Sihanouk',     'ព្រះសីហនុ',     10.6253, 103.5234),
    ('13',  'Preah Vihear',       'ព្រះវិហារ',     13.8075, 104.9740),
    ('14', 'Prey Veng',          'ព្រៃវែង',       11.4868, 105.3253),
    ('15', 'Pursat',             'ពោធិ៍សាត់',     12.5388, 103.9192),
    ('16',  'Ratanakiri',         'រតនគិរី',       13.7394, 106.9873),
    ('17',  'Siem Reap',          'សៀមរាប',        13.3671, 103.8448),
    ('19',  'Stung Treng',        'ស្ទឹងត្រែង',    13.5259, 105.9683),
    ('20', 'Svay Rieng',         'ស្វាយរៀង',      11.0878, 105.7993),
    ('21',  'Takeo',              'តាកែវ',         10.9908, 104.7850),
    ('25', 'Tboung Khmum',       'ត្បូងឃ្មុំ',    11.9100, 105.6500);

CREATE TABLE today_values (
    key           VARCHAR(20) NOT NULL,
    province_code VARCHAR(4) REFERENCES provinces(code) ON DELETE CASCADE,
    payload       JSONB       NOT NULL,
    source        VARCHAR(100),
    source_url    VARCHAR(500),
    fetched_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    valid_until   TIMESTAMPTZ
);
CREATE UNIQUE INDEX today_values_key_province_uq ON today_values (key, (coalesce(province_code, '')));

CREATE TABLE today_alerts (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    external_id    VARCHAR(100),
    level          VARCHAR(10) NOT NULL,
    title_en       VARCHAR(200) NOT NULL,
    title_km       VARCHAR(400),
    body_en        VARCHAR(2000),
    body_km        VARCHAR(4000),
    province_codes TEXT[] NOT NULL DEFAULT '{}',
    source_name    VARCHAR(100) NOT NULL,
    source_url     VARCHAR(500),
    starts_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at     TIMESTAMPTZ NOT NULL,
    created_by     UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT today_alerts_level CHECK (level IN ('info', 'watch', 'warning', 'emergency'))
);
CREATE UNIQUE INDEX today_alerts_external_uq ON today_alerts (external_id) WHERE external_id IS NOT NULL;
CREATE INDEX today_alerts_active_idx ON today_alerts (expires_at);

CREATE TABLE today_holidays (
    date    DATE PRIMARY KEY,
    name_en VARCHAR(120) NOT NULL,
    name_km VARCHAR(240)
);
