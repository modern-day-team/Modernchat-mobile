class MessageTimeFormatter {
  MessageTimeFormatter._();

  static final Map<String, String> _timeCache = {};
  static final Map<String, String> _dateCache = {};
  static final Map<String, String> _dayKeyCache = {};

  static String dayKey(String value) {
    final cached = _dayKeyCache[value];
    if (cached != null) return cached;

    final date = DateTime.tryParse(value)?.toLocal();
    final key = date == null
        ? (value.length >= 10 ? value.substring(0, 10) : '')
        : '${date.year}-${date.month.toString().padLeft(2, '0')}-${date.day.toString().padLeft(2, '0')}';
    _cache(_dayKeyCache, value, key);
    return key;
  }

  static bool sameDay(String a, String b) {
    final first = dayKey(a);
    final second = dayKey(b);
    return first.isNotEmpty && first == second;
  }

  static String time(String value) {
    final cached = _timeCache[value];
    if (cached != null) return cached;

    final date = DateTime.tryParse(value)?.toLocal();
    final label = date == null
        ? ''
        : '${date.hour.toString().padLeft(2, '0')}:${date.minute.toString().padLeft(2, '0')}';
    _cache(_timeCache, value, label);
    return label;
  }

  static String date(String value) {
    final now = DateTime.now();
    // 用当天日期做缓存键：今天/昨天不缓存，绝对日期在当天内可复用，
    // 同时避免把每秒变化的时间戳塞进 dayKey 缓存。
    final todayKey =
        '${now.year}-${now.month.toString().padLeft(2, '0')}-${now.day.toString().padLeft(2, '0')}';
    final cacheKey = '$todayKey:$value';
    final cached = _dateCache[cacheKey];
    if (cached != null) return cached;

    final date = DateTime.tryParse(value)?.toLocal();
    if (date == null) return '';

    final today = DateTime(now.year, now.month, now.day);
    final target = DateTime(date.year, date.month, date.day);
    final days = today.difference(target).inDays;

    if (days == 0) return '今天';
    if (days == 1) return '昨天';

    final absolute = date.year == now.year
        ? '${date.month}月${date.day}日'
        : '${date.year}年${date.month}月${date.day}日';
    _cache(_dateCache, cacheKey, absolute);
    return absolute;
  }

  static void _cache(Map<String, String> cache, String key, String value) {
    if (cache.length >= 300) cache.clear();
    cache[key] = value;
  }
}
