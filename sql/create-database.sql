-- Run this file in MySQL Workbench if your application user cannot create a database.
-- The application creates the tables from src/dacn/data/schema.sql on its first connection.
CREATE DATABASE IF NOT EXISTS minimart_demo
    CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE minimart_demo;

-- Workbench: open src/dacn/data/schema.sql, select minimart_demo as default schema, run.
-- No passwords or employee seeds are in this script. The application imports
-- data/minimart.dat only if explicitly enabled and the database is empty.
