

git checkout -b v1.00-stable
git push --set-upstream origin v1.00-stable

git add .
git commit -m "release: v1.00-20S"
git tag -a v1.00-20S -m "Release v1.00-20S"

git push
git push origin v1.00-20S
git push origin main
git log --oneline -5
