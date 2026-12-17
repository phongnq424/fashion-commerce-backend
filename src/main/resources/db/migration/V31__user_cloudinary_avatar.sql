-- avatar_key already exists in V1; this migration only protects ownership of new avatar keys.
ALTER TABLE users ADD CONSTRAINT ck_users_avatar_key CHECK (
    avatar_key IS NULL OR avatar_key ~ (
        '^cld:public:fashion-commerce/public/users/' || id::text || '/avatar/[a-f0-9-]{36}\.(jpg|png)$'
    )
);
