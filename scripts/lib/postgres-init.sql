-- Runs once, on first initialisation of the local dev Postgres volume.
--
-- POSTGRES_DB already created `booking`; this adds the second logical database
-- so the two services never share tables even though they share a container.
CREATE DATABASE payment OWNER eventim;
