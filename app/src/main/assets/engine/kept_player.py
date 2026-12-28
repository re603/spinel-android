"""Keeps what was worked out about YouTube's player between runs.

Before a video's streams can be listed, yt-dlp has to take YouTube's player
script apart, which takes a phone many seconds. The result only changes when
YouTube publishes a new player, so it is stored here and used again until
then. Whatever goes wrong in this file, yt-dlp carries on as if it were not
there.
"""

try:
    from yt_dlp.extractor.youtube.jsc._builtin.quickjs import QuickJSJCP
    from yt_dlp.extractor.youtube.jsc.provider import register_preference, register_provider

    @register_provider
    class KeptPlayerQuickJSJCP(QuickJSJCP):
        PROVIDER_NAME = 'quickjs-kept'
        _ENABLE_PREPROCESSED_PLAYER_CACHE = True

        def _forget(self, requests):
            for url in {request.input.player_url for request in requests}:
                try:
                    self.ie.cache.store(self._CACHE_SECTION, f'player:{url}', None)
                except Exception:
                    pass

        def _real_bulk_solve(self, /, requests):
            # A stored player that stops giving answers is dropped, so that
            # the next run works it out afresh.
            try:
                for response in super()._real_bulk_solve(requests):
                    if response.error:
                        self._forget([response.request])
                    yield response
            except Exception:
                self._forget(requests)
                raise

    @register_preference(KeptPlayerQuickJSJCP)
    def _preference(provider, requests):
        return 2000
except Exception:
    pass

try:
    import inspect

    from yt_dlp.extractor.youtube._video import YoutubeIE

    _load = YoutubeIE._load_player_data_from_cache
    _store = YoutubeIE._store_player_data_to_cache

    if all('use_disk_cache' in inspect.signature(f).parameters for f in (_load, _store)):
        # The player's version stamp is fixed for a given player script;
        # keeping it saves downloading the script again just to read it.
        def _load_kept(self, name, *args, **kwargs):
            if name == 'sts':
                kwargs['use_disk_cache'] = True
            return _load(self, name, *args, **kwargs)

        def _store_kept(self, data, name, *args, **kwargs):
            if name == 'sts':
                kwargs['use_disk_cache'] = True
            return _store(self, data, name, *args, **kwargs)

        YoutubeIE._load_player_data_from_cache = _load_kept
        YoutubeIE._store_player_data_to_cache = _store_kept
except Exception:
    pass
