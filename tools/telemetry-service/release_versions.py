"""Latest stable release metadata; failures retain the last verified release."""
import json
import re
from pathlib import Path
from urllib.request import Request, urlopen


def version_key(value):
    match = re.fullmatch(r'(\d+(?:\.\d+)+)(?:-(?:beta|debug|benchmark))?', value or '')
    return tuple(map(int, match[1].split('.'))) if match else ()


class ReleaseVersions:
    url = 'https://api.github.com/repos/Yaronluo/BILI-For-Android-TV/releases/latest'

    def __init__(self, cache=None):
        self.cache = Path(cache) if cache else None
        self.production = ''
        if self.cache:
            try:
                value = json.loads(self.cache.read_text())['version']
                if re.fullmatch(r'\d+(?:\.\d+)+', value):
                    self.production = value
            except (OSError, ValueError, KeyError, TypeError):
                pass

    def refresh(self):
        try:
            request = Request(self.url, headers={'Accept': 'application/vnd.github+json',
                                                'User-Agent': 'BILI-management'})
            with urlopen(request, timeout=3) as response:
                body = response.read(65537)
            if len(body) > 65536:
                return
            release = json.loads(body)
            value = release['tag_name'].removeprefix('v')
            if release.get('draft') or release.get('prerelease') or not re.fullmatch(r'\d+(?:\.\d+)+', value):
                return
            self.production = value
            if self.cache:
                temporary = self.cache.with_suffix('.tmp')
                temporary.write_text(json.dumps({'version': value}) + '\n')
                temporary.replace(self.cache)
        except (OSError, ValueError, KeyError, TypeError):
            pass
