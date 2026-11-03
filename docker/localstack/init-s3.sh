#!/bin/sh
set -eu
if ! awslocal s3api head-bucket --bucket weave-dev-files >/dev/null 2>&1; then
  awslocal s3api create-bucket --bucket weave-dev-files --region ap-northeast-2 --create-bucket-configuration LocationConstraint=ap-northeast-2
fi
awslocal s3api put-bucket-cors --bucket weave-dev-files --cors-configuration '{"CORSRules":[{"AllowedOrigins":["http://localhost:5173","http://127.0.0.1:5173"],"AllowedMethods":["GET","PUT","HEAD"],"AllowedHeaders":["*"],"ExposeHeaders":["ETag"],"MaxAgeSeconds":3600}]}'
