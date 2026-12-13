-- Who the statements that follow run as. Included at the top of each pilot test: \ir as_user.sql
--
--   perform pg_temp.as_user('<user id>');  a signed-in user: the API's `authenticated` role, with that user's JWT
--                                           claims, as PostgREST sets them for a request
--   perform pg_temp.as_anon();             no one signed in: the `anon` role
--   perform pg_temp.as_postgres();         back to the migrations' role, the one the Edge Functions use
--
-- They work inside a do block too, so one block can read a table as several users in turn. (`select` them outside one.)

create function pg_temp.as_user(p_user uuid) returns void language plpgsql as $$
begin
    perform set_config('role', 'none', false);
    perform set_config('request.jwt.claim.sub', p_user::text, false);
    perform set_config('request.jwt.claims', json_build_object('sub', p_user, 'role', 'authenticated')::text, false);
    perform set_config('role', 'authenticated', false);
end
$$;

create function pg_temp.as_anon() returns void language plpgsql as $$
begin
    perform set_config('role', 'none', false);
    perform set_config('request.jwt.claim.sub', '', false);
    perform set_config('request.jwt.claims', json_build_object('role', 'anon')::text, false);
    perform set_config('role', 'anon', false);
end
$$;

create function pg_temp.as_postgres() returns void language plpgsql as $$
begin
    perform set_config('role', 'none', false);
    perform set_config('request.jwt.claim.sub', '', false);
    perform set_config('request.jwt.claims', '', false);
end
$$;
