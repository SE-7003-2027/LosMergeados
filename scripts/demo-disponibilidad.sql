-- Datos para una base local de demo con las migraciones V1–V4 aplicadas.
INSERT INTO books (title, author, genre, format, status, source_id)
VALUES
    ('El Principito', 'Antoine de Saint-Exupéry', 'Fábula',
     'BOOK', 'COMPLETED', 'demo:disponibilidad:9786075772523'),
    ('Batman: Dark Age', 'Mark Russell', 'Superhéroes',
     'COMIC', 'COMPLETED', 'demo:disponibilidad:QDKAG001'),
    ('Batman And The Son', 'Grant Morrison', 'Superhéroes',
     'COMIC', 'COMPLETED', 'demo:disponibilidad:QBVIN011'),
    ('One Piece n.º 2', 'Eiichiro Oda', 'Aventura',
     'MANGA', 'ONGOING', 'demo:disponibilidad:QMOPI002'),
    ('One Piece 3 en 1 n.º 2', 'Eiichiro Oda', 'Aventura',
     'MANGA', 'ONGOING', 'demo:disponibilidad:QOPIE002')
ON CONFLICT DO NOTHING;

INSERT INTO physical_offer_observations
    (book_id, edition, edition_identifier, source, offer_url, observed_on)
SELECT books.id, evidence.edition, evidence.code,
       'Panini México', evidence.url, DATE '2026-12-15'
FROM (VALUES
    ('demo:disponibilidad:QDKAG001', 'Batman: Dark Age · números 1–6 recopilados',
     'SKU QDKAG001', 'https://tiendapanini.com.mx/batman-dark-age'),
    ('demo:disponibilidad:QBVIN011', 'Batman And The Son · Batman Vintage',
     'SKU QBVIN011', 'https://tiendapanini.com.mx/batman-and-the-son'),
    ('demo:disponibilidad:QMOPI002', 'One Piece · tankōbon n.º 2',
     'SKU QMOPI002', 'https://tiendapanini.com.mx/one-piece-n2')
) AS evidence(source_id, edition, code, url)
JOIN books ON books.source_id = evidence.source_id
ON CONFLICT DO NOTHING;
