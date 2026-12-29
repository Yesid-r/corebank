\getenv api_password API_PASSWORD
SELECT 'CREATE USER corebank_api IN ROLE corebank_api_role'
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'corebank_api') \gexec
ALTER USER corebank_api PASSWORD :'api_password';
