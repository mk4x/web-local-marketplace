-- images are stored on our own server, so they are relative paths
-- like listings/abc.jpg, not http urls
create domain image_path as text
check (value ~ '^[a-z0-9_]{1,32}/[A-Za-z0-9._-]{1,128}$');

create domain image_path_list as image_path[]
check (cardinality(value) <= 20);

-- the view depends on listings_current, so it has to go while we change the type
-- didnt work when just changing the http_url rule, better to just add another relative type
drop view current_listings;

alter table listing_versions alter column image_urls drop default;
alter table listing_versions alter column image_urls type image_path_list
using cast(cast(image_urls as text[]) as image_path_list);
alter table listing_versions alter column image_urls set default '{}';

alter table listings_current alter column image_urls type image_path_list
using cast(cast(image_urls as text[]) as image_path_list);

create view current_listings as
select *
from listings_current
where not is_deleted;
