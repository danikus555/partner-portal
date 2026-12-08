# Headers passed to the services (included by default.conf).
proxy_set_header Host $host;
proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
proxy_set_header X-Forwarded-Proto $forwarded_proto;
proxy_set_header X-Request-Id $request_id;
proxy_hide_header X-Powered-By;
proxy_read_timeout 60s;
