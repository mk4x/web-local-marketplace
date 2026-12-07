-- expect V3 with seed migrations before this hence V4

alter domain http_url drop constraint http_url_check;
alter domain http_url add constraint http_url_check check (
    value ~* '^https?://[^[:space:]]+$'
    or value ~ '^[a-z0-9_]{1,32}/[A-Za-z0-9._-]{1,128}$' -- allow relative links like listings/abc.jpg
);
