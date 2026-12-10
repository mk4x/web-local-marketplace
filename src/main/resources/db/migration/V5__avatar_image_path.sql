-- Avatars are stored on our own server, so they are relative paths
-- like avatars/abc.png, not http urls.
create domain avatar_path as text
check (value ~ '^avatars/[A-Za-z0-9._-]{1,128}$');

drop view current_users;

alter table user_versions alter column avatar_url type avatar_path
using cast(avatar_url as avatar_path);

create view current_users as
select
    u.id as user_id,
    v.version,
    v.created_at as updated_at,
    v.email,
    v.display_name,
    v.phone,
    v.bio,
    v.avatar_url,
    v.locale,
    v.home_location
from users as u
inner join user_versions as v
    on v.user_id = u.id
    and v.version = u.current_version
where not u.current_is_deleted;