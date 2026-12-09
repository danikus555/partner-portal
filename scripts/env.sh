# Reads .env like docker compose does (KEY=value, values may contain spaces); sourced by the other scripts.
load_env() {
  [ -f "${1:-.env}" ] || { echo "No ${1:-.env} (copy .env.example)"; exit 1; }
  while IFS= read -r line || [ -n "$line" ]; do
    case "$line" in ''|'#'*) continue ;; esac
    key=${line%%=*}; val=${line#*=}
    case "$val" in \"*\") val=${val#\"}; val=${val%\"} ;; \'*\') val=${val#\'}; val=${val%\'} ;; esac
    export "$key=$val"
  done < "${1:-.env}"
}
