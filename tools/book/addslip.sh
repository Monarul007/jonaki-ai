# source addslip.sh; add OLD NEW [OLD NEW ...]  -> appends OCR slip pairs to autodraft.py
ADDSLIP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
add () {
    python -I -X utf8 - "$ADDSLIP_DIR/autodraft.py" "$@" <<'EOF'
import sys
p=sys.argv[1]; s=open(p,encoding="utf8").read()
pairs=sys.argv[2:]; new="".join(f', ("{pairs[i]}", "{pairs[i+1]}")' for i in range(0,len(pairs),2))
i=s.index("OCR_SLIPS"); j=s.index(")]",i)+1
open(p,"w",encoding="utf8").write(s[:j]+new+s[j:])
EOF
}
