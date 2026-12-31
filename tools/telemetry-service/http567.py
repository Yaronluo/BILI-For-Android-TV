"""Strict, bounded technical enums. No URL, host, IP, header value or response text."""
import json
import re

PHASES = {'initial', 'backup', 'refresh', 'downgrade', 'retry', 'quality', 'lifecycle', 'give_up'}
OUTCOMES = {'progress_30s', 'gave_up', 'user_exit', 'background', 'paused', 'timeout'}


def integer(value, maximum):
    if type(value) is not int or not 0 <= value <= maximum:
        raise ValueError('invalid HTTP567 integer')


def request(value):
    keys = {'atMs', 'track', 'cdn', 'node', 'route', 'phase', 'range', 'protocol', 'status', 'responseType', 'responseSize'}
    if not isinstance(value, dict) or set(value) != keys:
        raise ValueError('invalid HTTP567 request fields')
    if value['track'] not in {'audio', 'video', 'muxed', 'unknown'} or value['cdn'] not in {'mcdn', 'upos', 'bilivideo', 'other', 'unknown'}:
        raise ValueError('invalid HTTP567 route enum')
    if value['phase'] not in PHASES or value['protocol'] not in {'h1', 'h2', 'other', 'unknown'}:
        raise ValueError('invalid HTTP567 transport enum')
    if value['responseType'] not in {'json', 'html', 'binary', 'video', 'audio', 'other', 'unknown'} or value['responseSize'] not in {'empty', 'small', 'medium', 'large', 'unknown'}:
        raise ValueError('invalid HTTP567 response enum')
    if type(value['range']) is not bool:
        raise ValueError('invalid HTTP567 range')
    for key, maximum in [('atMs', 7 * 86400000), ('node', 16), ('route', 32), ('status', 599)]:
        integer(value[key], maximum)
    if value['status'] and value['status'] < 100:
        raise ValueError('invalid HTTP567 status')


def validate(value):
    keys = {'trace', 'failure', 'requests', 'actions', 'outcome', 'observedMs', 'stableMs', 'progressMs', 'videoObserved', 'errors', 'truncated'}
    if not isinstance(value, dict) or set(value) != keys or len(json.dumps(value).encode()) > 8192:
        raise ValueError('invalid HTTP567 evidence fields')
    if not isinstance(value['trace'], str) or not re.fullmatch(r'[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}', value['trace']):
        raise ValueError('invalid HTTP567 trace')
    request(value['failure'])
    if value['failure']['status'] != 567:
        raise ValueError('invalid HTTP567 failure')
    if not isinstance(value['requests'], list) or len(value['requests']) > 12:
        raise ValueError('invalid HTTP567 requests')
    for item in value['requests']:
        request(item)
    if not isinstance(value['actions'], list) or len(value['actions']) > 8:
        raise ValueError('invalid HTTP567 actions')
    for action in value['actions']:
        if not isinstance(action, dict) or set(action) != {'atMs', 'kind'} or action['kind'] not in PHASES:
            raise ValueError('invalid HTTP567 action')
        integer(action['atMs'], 7 * 86400000)
    if value['outcome'] not in OUTCOMES or type(value['videoObserved']) is not bool or type(value['truncated']) is not bool:
        raise ValueError('invalid HTTP567 observation')
    for key, maximum in [('observedMs', 120000), ('stableMs', 30000), ('progressMs', 120000), ('errors', 999)]:
        integer(value[key], maximum)
    if not value['errors'] or value['stableMs'] > value['observedMs']:
        raise ValueError('invalid HTTP567 observation duration')
    if value['outcome'] == 'progress_30s' and (value['stableMs'] != 30000 or not value['progressMs']):
        raise ValueError('unproven HTTP567 progress')
    if value['outcome'] == 'timeout' and value['observedMs'] != 120000:
        raise ValueError('premature HTTP567 timeout')
