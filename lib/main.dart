import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_colorpicker/flutter_colorpicker.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:permission_handler/permission_handler.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const FayroozApp());
}

class FayroozApp extends StatelessWidget {
  const FayroozApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Fayrooz المترجم الفوري',
      debugShowCheckedModeBanner: false,
      locale: const Locale('ar'),
      supportedLocales: const [Locale('ar')],
      localizationsDelegates: const [
        GlobalMaterialLocalizations.delegate,
        GlobalWidgetsLocalizations.delegate,
        GlobalCupertinoLocalizations.delegate,
      ],
      theme: ThemeData(
        useMaterial3: true,
        brightness: Brightness.dark,
        colorSchemeSeed: const Color(0xFF0EA5E9),
        scaffoldBackgroundColor: const Color(0xFF0B1120),
        cardTheme: CardTheme(
          color: const Color(0xFF151F32),
          elevation: 0,
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(18),
            side: BorderSide(color: Colors.white.withOpacity(0.08)),
          ),
        ),
      ),
      home: const HomeScreen(),
    );
  }
}

class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> with WidgetsBindingObserver {
  static const MethodChannel _channel = MethodChannel('com.fayrooz.translator/native');

  final TextEditingController _apiKeyController = TextEditingController();
  bool _obscureApiKey = true;
  bool _isRunning = false;
  bool _hasOverlayPerm = false;
  bool _hasMicPerm = false;

  final List<String> _languages = const [
    'العربية (فصحى معاصرة)',
    'العربية (لهجة مصرية)',
    'العربية (لهجة شامية)',
    'العربية (لهجة خليجية)',
    'العربية (لهجة مغاربية)',
    'العربية (لهجة سودانية)',
    'العربية (لهجة يمنية)',
    'الإنجليزية (English)',
    'الفرنسية (Français)',
    'الإسبانية (Español)',
    'الألمانية (Deutsch)',
    'التركية (Türkçe)',
    'الفارسية (فارسی)',
    'الروسية (Русский)',
    'اليابانية (日本語)',
    'الكورية (한국어)',
  ];

  final List<String> _models = const [
    'gemini-2.5-flash',
    'gemini-2.5-flash-lite',
    'gemini-2.5-pro',
  ];

  String _selectedLang = 'العربية (فصحى معاصرة)';
  String _selectedModel = 'gemini-2.5-flash';

  bool _dubbingEnabled = true;
  double _dubbingVolume = 1.0;
  bool _dubbingMuted = false;
  double _systemVolume = 0.35;
  bool _systemMuted = false;

  double _fontSize = 20.0;
  int _maxLines = 3;
  Color _textColor = Colors.white;
  Color _bgColor = const Color(0xFF0F172A);
  double _bgOpacity = 0.82;
  bool _boxLocked = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _loadSettings();
    _checkPermissionsAndState();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _apiKeyController.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _checkPermissionsAndState();
    } else if (state == AppLifecycleState.paused) {
      _saveSettings();
    }
  }

  Future<void> _loadSettings() async {
    final prefs = await SharedPreferences.getInstance();
    setState(() {
      _apiKeyController.text = prefs.getString('apiKey') ?? '';
      final savedLang = prefs.getString('targetLang') ?? _languages.first;
      _selectedLang = _languages.contains(savedLang) ? savedLang : _languages.first;
      final savedModel = prefs.getString('modelName') ?? _models.first;
      _selectedModel = _models.contains(savedModel) ? savedModel : _models.first;

      _dubbingEnabled = prefs.getBool('dubbingEnabled') ?? true;
      _dubbingVolume = prefs.getDouble('dubbingVolume') ?? 1.0;
      _dubbingMuted = prefs.getBool('dubbingMuted') ?? false;
      _systemVolume = prefs.getDouble('systemVolume') ?? 0.35;
      _systemMuted = prefs.getBool('systemMuted') ?? false;

      _fontSize = prefs.getDouble('fontSize') ?? 20.0;
      _maxLines = prefs.getInt('maxLines') ?? 3;
      _textColor = Color(prefs.getInt('textColor') ?? Colors.white.value);
      _bgColor = Color(prefs.getInt('bgColor') ?? const Color(0xFF0F172A).value);
      _bgOpacity = prefs.getDouble('bgOpacity') ?? 0.82;
      _boxLocked = prefs.getBool('boxLocked') ?? false;
    });
  }

  Future<void> _saveSettings() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString('apiKey', _apiKeyController.text.trim());
    await prefs.setString('targetLang', _selectedLang);
    await prefs.setString('modelName', _selectedModel);
    await prefs.setBool('dubbingEnabled', _dubbingEnabled);
    await prefs.setDouble('dubbingVolume', _dubbingVolume);
    await prefs.setBool('dubbingMuted', _dubbingMuted);
    await prefs.setDouble('systemVolume', _systemVolume);
    await prefs.setBool('systemMuted', _systemMuted);
    await prefs.setDouble('fontSize', _fontSize);
    await prefs.setInt('maxLines', _maxLines);
    await prefs.setInt('textColor', _textColor.value);
    await prefs.setInt('bgColor', _bgColor.value);
    await prefs.setDouble('bgOpacity', _bgOpacity);
    await prefs.setBool('boxLocked', _boxLocked);

    if (_isRunning) {
      await _channel.invokeMethod('updateLiveConfig', _buildConfigMap());
    }
  }

  Map<String, dynamic> _buildConfigMap() {
    return {
      'apiKey': _apiKeyController.text.trim(),
      'modelName': _selectedModel,
      'targetLang': _selectedLang,
      'dubbingEnabled': _dubbingEnabled,
      'dubbingVolume': _dubbingVolume,
      'dubbingMuted': _dubbingMuted,
      'systemVolume': _systemVolume,
      'systemMuted': _systemMuted,
      'fontSize': _fontSize,
      'maxLines': _maxLines,
      'textColor': _textColor.value,
      'bgColor': _bgColor.value,
      'bgOpacity': _bgOpacity,
      'boxLocked': _boxLocked,
    };
  }

  Future<void> _checkPermissionsAndState() async {
    final overlay = await _channel.invokeMethod<bool>('hasOverlayPermission') ?? false;
    final mic = await Permission.microphone.isGranted;
    final running = await _channel.invokeMethod<bool>('isServiceRunning') ?? false;
    if (!mounted) return;
    setState(() {
      _hasOverlayPerm = overlay;
      _hasMicPerm = mic;
      _isRunning = running;
    });
  }

  Future<void> _toggleTranslation() async {
    if (_isRunning) {
      await _channel.invokeMethod('stopLiveTranslation');
      setState(() => _isRunning = false);
      return;
    }

    if (_apiKeyController.text.trim().isEmpty) {
      _showSnack('أدخل مفتاح Gemini API أولاً');
      return;
    }

    if (!_hasMicPerm) {
      final status = await Permission.microphone.request();
      await Permission.notification.request();
      setState(() => _hasMicPerm = status.isGranted);
      if (!status.isGranted) {
        _showSnack('يجب منح إذن الصوت لالتقاط صوت النظام');
        return;
      }
    }

    if (!_hasOverlayPerm) {
      await _channel.invokeMethod('requestOverlayPermission');
      _showSnack('فعّل إذن الظهور فوق التطبيقات ثم اضغط تشغيل مرة أخرى');
      return;
    }

    await _saveSettings();
    try {
      final started = await _channel.invokeMethod<bool>('startLiveTranslation', _buildConfigMap()) ?? false;
      if (mounted) {
        setState(() => _isRunning = started);
      }
    } on PlatformException catch (e) {
      _showSnack(e.message ?? 'تعذر بدء الالتقاط');
    }
  }

  void _showSnack(String msg) {
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(msg), behavior: SnackBarBehavior.floating),
    );
  }

  void _openColorPicker({required bool isTextColor}) {
    Color tempColor = isTextColor ? _textColor : _bgColor;
    showDialog(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: const Color(0xFF151F32),
        title: Text(isTextColor ? 'اختر لون النص' : 'اختر لون خلفية الصندوق'),
        content: SingleChildScrollView(
          child: ColorPicker(
            pickerColor: tempColor,
            onColorChanged: (c) => tempColor = c,
            enableAlpha: false,
            labelTypes: const [],
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('إلغاء'),
          ),
          FilledButton(
            onPressed: () {
              setState(() {
                if (isTextColor) {
                  _textColor = tempColor;
                } else {
                  _bgColor = tempColor;
                }
              });
              _saveSettings();
              Navigator.pop(ctx);
            },
            child: const Text('تطبيق'),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Directionality(
      textDirection: TextDirection.rtl,
      child: Scaffold(
        appBar: AppBar(
          backgroundColor: const Color(0xFF0B1120),
          title: const Row(
            children: [
              Icon(Icons.translate_rounded, color: Color(0xFF38BDF8)),
              SizedBox(width: 10),
              Text('Fayrooz المترجم الفوري', style: TextStyle(fontWeight: FontWeight.bold, fontSize: 19)),
            ],
          ),
          actions: [
            IconButton(
              tooltip: _boxLocked ? 'فك قفل الصندوق' : 'قفل موقع الصندوق',
              icon: Icon(
                _boxLocked ? Icons.lock_rounded : Icons.lock_open_rounded,
                color: _boxLocked ? const Color(0xFFF59E0B) : Colors.white70,
              ),
              onPressed: () {
                setState(() => _boxLocked = !_boxLocked);
                _saveSettings();
              },
            ),
          ],
        ),
        body: ListView(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 110),
          children: [
            _buildPreviewCard(),
            const SizedBox(height: 14),

            if (!_hasOverlayPerm || !_hasMicPerm) _buildPermissionsCard(),
            if (!_hasOverlayPerm || !_hasMicPerm) const SizedBox(height: 14),

            Card(
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text('اللغة ومحرك الترجمة الفورية',
                        style: TextStyle(fontWeight: FontWeight.bold, fontSize: 16, color: Color(0xFF38BDF8))),
                    const SizedBox(height: 6),
                    Text(
                      'اكتشاف تلقائي للغة الفيديو وجنس المتحدث (مذكر/مؤنث) + ترجمة حرفية فورية بدون تأخير',
                      style: TextStyle(fontSize: 12.5, color: Colors.white.withOpacity(0.7)),
                    ),
                    const SizedBox(height: 14),
                    DropdownButtonFormField<String>(
                      value: _selectedLang,
                      decoration: const InputDecoration(
                        labelText: 'ترجم إلى',
                        border: OutlineInputBorder(),
                        contentPadding: EdgeInsets.symmetric(horizontal: 12, vertical: 12),
                      ),
                      items: _languages
                          .map((lang) => DropdownMenuItem(value: lang, child: Text(lang)))
                          .toList(),
                      onChanged: (val) {
                        if (val != null) {
                          setState(() => _selectedLang = val);
                          _saveSettings();
                        }
                      },
                    ),
                    const SizedBox(height: 12),
                    DropdownButtonFormField<String>(
                      value: _selectedModel,
                      decoration: const InputDecoration(
                        labelText: 'نموذج Gemini السحابي',
                        border: OutlineInputBorder(),
                        contentPadding: EdgeInsets.symmetric(horizontal: 12, vertical: 12),
                      ),
                      items: _models
                          .map((m) => DropdownMenuItem(value: m, child: Text(m)))
                          .toList(),
                      onChanged: (val) {
                        if (val != null) {
                          setState(() => _selectedModel = val);
                          _saveSettings();
                        }
                      },
                    ),
                    const SizedBox(height: 12),
                    TextField(
                      controller: _apiKeyController,
                      obscureText: _obscureApiKey,
                      onChanged: (_) => _saveSettings(),
                      decoration: InputDecoration(
                        labelText: 'مفتاح Gemini API',
                        hintText: 'AIzaSy...',
                        border: const OutlineInputBorder(),
                        suffixIcon: IconButton(
                          icon: Icon(_obscureApiKey ? Icons.visibility : Icons.visibility_off),
                          onPressed: () => setState(() => _obscureApiKey = !_obscureApiKey),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 14),

            Card(
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        const Text('الدبلجة الصوتية والتحكم بالصوت',
                            style: TextStyle(fontWeight: FontWeight.bold, fontSize: 16, color: Color(0xFF38BDF8))),
                        Switch(
                          value: _dubbingEnabled,
                          onChanged: (v) {
                            setState(() => _dubbingEnabled = v);
                            _saveSettings();
                          },
                        ),
                      ],
                    ),
                    const SizedBox(height: 8),
                    Row(
                      children: [
                        IconButton(
                          icon: Icon(
                            _dubbingMuted || !_dubbingEnabled ? Icons.volume_off_rounded : Icons.record_voice_over_rounded,
                            color: _dubbingMuted || !_dubbingEnabled ? Colors.redAccent : const Color(0xFF38BDF8),
                          ),
                          onPressed: () {
                            setState(() => _dubbingMuted = !_dubbingMuted);
                            _saveSettings();
                          },
                        ),
                        const Text('صوت الدبلجة'),
                        Expanded(
                          child: Slider(
                            value: _dubbingMuted ? 0 : _dubbingVolume,
                            onChanged: _dubbingEnabled
                                ? (v) {
                                    setState(() {
                                      _dubbingVolume = v;
                                      if (v > 0) _dubbingMuted = false;
                                    });
                                    _saveSettings();
                                  }
                                : null,
                          ),
                        ),
                        Text('${((_dubbingMuted ? 0 : _dubbingVolume) * 100).round()}%'),
                      ],
                    ),
                    Row(
                      children: [
                        IconButton(
                          icon: Icon(
                            _systemMuted ? Icons.volume_off_rounded : Icons.volume_up_rounded,
                            color: _systemMuted ? Colors.redAccent : const Color(0xFF10B981),
                          ),
                          onPressed: () {
                            setState(() => _systemMuted = !_systemMuted);
                            _saveSettings();
                            _channel.invokeMethod('setSystemMediaVolume', {
                              'volume': _systemVolume,
                              'muted': _systemMuted,
                            });
                          },
                        ),
                        const Text('صوت الفيديو'),
                        Expanded(
                          child: Slider(
                            value: _systemMuted ? 0 : _systemVolume,
                            onChanged: (v) {
                              setState(() {
                                _systemVolume = v;
                                if (v > 0) _systemMuted = false;
                              });
                              _saveSettings();
                              _channel.invokeMethod('setSystemMediaVolume', {
                                'volume': _systemVolume,
                                'muted': _systemMuted,
                              });
                            },
                          ),
                        ),
                        Text('${((_systemMuted ? 0 : _systemVolume) * 100).round()}%'),
                      ],
                    ),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 14),

            Card(
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text('تخصيص صندوق الترجمة العائم',
                        style: TextStyle(fontWeight: FontWeight.bold, fontSize: 16, color: Color(0xFF38BDF8))),
                    const SizedBox(height: 12),

                    Row(
                      children: [
                        const Text('حجم الخط:'),
                        Expanded(
                          child: Slider(
                            min: 14,
                            max: 36,
                            divisions: 22,
                            value: _fontSize,
                            onChanged: (v) {
                              setState(() => _fontSize = v);
                              _saveSettings();
                            },
                          ),
                        ),
                        Text('${_fontSize.round()}'),
                      ],
                    ),

                    Row(
                      children: [
                        const Text('عدد الأسطر:'),
                        Expanded(
                          child: Slider(
                            min: 1,
                            max: 6,
                            divisions: 5,
                            value: _maxLines.toDouble(),
                            onChanged: (v) {
                              setState(() => _maxLines = v.round());
                              _saveSettings();
                            },
                          ),
                        ),
                        Text('$_maxLines'),
                      ],
                    ),

                    Row(
                      children: [
                        const Text('شفافية الخلفية:'),
                        Expanded(
                          child: Slider(
                            min: 0.0,
                            max: 1.0,
                            value: _bgOpacity,
                            onChanged: (v) {
                              setState(() => _bgOpacity = v);
                              _saveSettings();
                            },
                          ),
                        ),
                        Text('${(_bgOpacity * 100).round()}%'),
                      ],
                    ),

                    const SizedBox(height: 10),
                    Row(
                      children: [
                        Expanded(
                          child: OutlinedButton.icon(
                            onPressed: () => _openColorPicker(isTextColor: true),
                            icon: CircleAvatar(backgroundColor: _textColor, radius: 10),
                            label: const Text('لون النص'),
                          ),
                        ),
                        const SizedBox(width: 10),
                        Expanded(
                          child: OutlinedButton.icon(
                            onPressed: () => _openColorPicker(isTextColor: false),
                            icon: CircleAvatar(backgroundColor: _bgColor, radius: 10),
                            label: const Text('لون الخلفية'),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 10),
                    SwitchListTile(
                      contentPadding: EdgeInsets.zero,
                      title: const Text('قفل موقع الصندوق العائم'),
                      subtitle: const Text('يمنع تحريك الصندوق بالخطأ أثناء المشاهدة'),
                      value: _boxLocked,
                      onChanged: (v) {
                        setState(() => _boxLocked = v);
                        _saveSettings();
                      },
                    ),
                  ],
                ),
              ),
            ),
          ],
        ),
        floatingActionButtonLocation: FloatingActionButtonLocation.centerFloat,
        floatingActionButton: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 16),
          child: SizedBox(
            width: double.infinity,
            height: 56,
            child: FilledButton.icon(
              style: FilledButton.styleFrom(
                backgroundColor: _isRunning ? Colors.redAccent : const Color(0xFF0EA5E9),
                foregroundColor: Colors.white,
                shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
              ),
              onPressed: _toggleTranslation,
              icon: Icon(_isRunning ? Icons.stop_rounded : Icons.play_arrow_rounded, size: 28),
              label: Text(
                _isRunning ? 'إيقاف الترجمة والدبلجة' : 'تشغيل الترجمة الفورية الآن',
                style: const TextStyle(fontSize: 17, fontWeight: FontWeight.bold),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildPreviewCard() {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
      decoration: BoxDecoration(
        color: _bgColor.withOpacity(_bgOpacity),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: Colors.white.withOpacity(0.18)),
      ),
      child: Column(
        children: [
          Text(
            'معاينة صندوق الترجمة العائم - اسحب الصندوق بحرية فوق أي فيديو',
            textAlign: TextAlign.center,
            maxLines: _maxLines,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(
              color: _textColor,
              fontSize: _fontSize,
              fontWeight: FontWeight.w500,
              shadows: const [Shadow(color: Colors.black87, blurRadius: 4, offset: Offset(1, 1))],
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildPermissionsCard() {
    return Card(
      color: const Color(0xFF1E293B),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text('الأذونات المطلوبة للتشغيل', style: TextStyle(fontWeight: FontWeight.bold)),
            const SizedBox(height: 8),
            if (!_hasOverlayPerm)
              ListTile(
                contentPadding: EdgeInsets.zero,
                leading: const Icon(Icons.layers_rounded, color: Colors.amber),
                title: const Text('الظهور فوق التطبيقات الأخرى'),
                trailing: FilledButton(
                  onPressed: () => _channel.invokeMethod('requestOverlayPermission'),
                  child: const Text('تفعيل'),
                ),
              ),
            if (!_hasMicPerm)
              ListTile(
                contentPadding: EdgeInsets.zero,
                leading: const Icon(Icons.graphic_eq_rounded, color: Colors.amber),
                title: const Text('إذن التقاط الصوت الداخلي'),
                trailing: FilledButton(
                  onPressed: () async {
                    await Permission.microphone.request();
                    await Permission.notification.request();
                    _checkPermissionsAndState();
                  },
                  child: const Text('منح'),
                ),
              ),
          ],
        ),
      ),
    );
  }
}
