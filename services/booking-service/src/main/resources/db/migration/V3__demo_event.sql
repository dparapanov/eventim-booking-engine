INSERT INTO event (id, name, venue, starts_at) VALUES
    ('11111111-1111-1111-1111-111111111111',
     'Eventim Demo Show',
     'Demo Arena',
     now() + interval '30 days');

INSERT INTO seat (id, event_id, section, row_label, number, price_minor, currency, status)
SELECT gen_random_uuid(),
       '11111111-1111-1111-1111-111111111111',
       s.section,
       r.row_label,
       n.number,
       s.price_minor,
       'EUR',
       'AVAILABLE'
  FROM (VALUES ('A', 12000::bigint), ('B', 8000::bigint)) AS s(section, price_minor)
 CROSS JOIN (VALUES ('1'), ('2')) AS r(row_label)
 CROSS JOIN generate_series(1, 10) AS n(number);
