git checkout -b v1.00-stable
git push --set-upstream origin v1.00-stable

git add .
git commit -m "release: v1.00-20"
git tag -a v1.00-20 -m "Release v1.00-20"

git push
git push origin v1.00-20
git push origin main
git log --oneline -5
