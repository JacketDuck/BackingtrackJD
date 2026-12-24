package com.backgroundjd.app;

import java.io.ByteArrayOutputStream;

/**
 * Porte fiel (mono) do encoder MP3 shine (C, fixed-point) para Java puro.
 *
 * <p>Origem: biblioteca shine (savonet/shine), arquivos {@code src/lib/*.c}
 * (layer3, l3subband, l3mdct, l3loop, l3bitstream, huffman, reservoir,
 * bitstream, tables), licenciada sob a GNU LGPL v2 (arquivo COPYING do
 * shine). Esta classe e uma traducao derivada desse codigo; ao distribuir,
 * mantenha o aviso da LGPL v2 junto do projeto.
 *
 * <p>Simplificacoes em relacao ao C, sem mudar o bitstream gerado:
 * <ul>
 *   <li>somente mono (a API recebe PCM mono); os demais parametros do shine
 *       sao mantidos: qualquer combinacao samplerate/bitrate aceita pelo
 *       {@code shine_check_config} funciona (MPEG-1/2/2.5 Layer III), nao so
 *       44100 Hz / 128 kbps;</li>
 *   <li>o bit writer acumula bits e entrega bytes completos, incluindo o
 *       flush final. O C so devolve multiplos de 4 bytes por chamada e perde
 *       o resto do cache no {@code shine_flush}; aqui o ultimo frame sai
 *       inteiro (o conteudo dos frames e o mesmo);</li>
 *   <li>guardas contra acessos fora da tabela que no C seriam comportamento
 *       indefinido e inalcancaveis no uso normal (indice de
 *       {@code steptabi} limitado a [0,127], {@code ln} negativo cai no
 *       caminho em ponto flutuante do {@code quantize}, stuffing negativo
 *       ignorado);</li>
 *   <li>correcao de dois bugs do shine que desalinham o stream: (a) em
 *       mono com bitrate alto o {@code mean_bits} por granule passa de
 *       4095 (limite do campo {@code part2_3_length}), o stuffing nao cabe
 *       nos granules e o C grava frames mais curtos que o header anuncia
 *       (ex.: 320 kbps a 44100 Hz nao decodifica); aqui o resto do frame e
 *       completado com bits ancilares (uns), como o comentario do
 *       {@code resvDrain} no {@code reservoir.c} previa. (b) quando a media
 *       de slots por frame e inteira (ex.: 48 kbps a 32000 Hz), o double
 *       cai em 215.999..., o {@code frac_slots} vira ~1 e todo frame sai
 *       com o bit de padding setado mas sem o byte de padding; aqui a
 *       media quase inteira e arredondada. Nos demais casos nada muda: a
 *       saida e byte a byte igual a do C.</li>
 * </ul>
 *
 * <p>Como no shine original, nao ha modelo psicoacustico: os scalefactors
 * sao sempre zero ({@code scalefac_compress = 0}, slen1 = slen2 = 0) e o
 * reservoir nunca acumula entre frames ({@code ResvMax = 0}, o excedente
 * vira stuffing no primeiro granule). O {@code main_data_begin} e sempre 0.
 */
public final class ShineMp3 {

    private ShineMp3() {
    }

    /**
     * Codifica PCM mono de 16 bits como MP3 (MPEG Layer III, mono).
     *
     * <p>O PCM e completado com zeros ate um multiplo de amostras por frame
     * (1152 no MPEG-1, 576 no MPEG-2/2.5), como um chamador do shine faria
     * ao alimentar {@code shine_encode_buffer} com o ultimo bloco parcial.
     * PCM vazio retorna um array vazio.
     *
     * @param pcmMono     amostras mono (nao pode ser {@code null})
     * @param sampleRate  44100, 48000 ou 32000 (MPEG-1); 22050, 24000 ou
     *                    16000 (MPEG-2); 11025, 12000 ou 8000 (MPEG-2.5)
     * @param bitrateKbps bitrate CBR aceito pelo shine para a versao MPEG do
     *                    {@code sampleRate} (ex.: 128 para 44100 Hz)
     * @return bytes do MP3 completo
     * @throws IllegalArgumentException se {@code pcmMono} for {@code null} ou
     *                                  se a combinacao samplerate/bitrate nao
     *                                  for suportada pelo shine
     */
    public static byte[] encode(short[] pcmMono, int sampleRate, int bitrateKbps) {
        if (pcmMono == null) {
            throw new IllegalArgumentException("pcmMono == null");
        }
        Encoder encoder = new Encoder(sampleRate, bitrateKbps);
        if (pcmMono.length == 0) {
            return new byte[0];
        }
        int samplesPerFrame = encoder.granulesPerFrame * GRANULE_SIZE;
        int frames = (pcmMono.length + samplesPerFrame - 1) / samplesPerFrame;
        short[] frame = new short[samplesPerFrame];
        for (int f = 0; f < frames; f++) {
            int base = f * samplesPerFrame;
            for (int i = 0; i < samplesPerFrame; i++) {
                int index = base + i;
                frame[i] = index < pcmMono.length ? pcmMono[index] : 0;
            }
            encoder.encodeFrame(frame);
        }
        encoder.bs.flushToByte();
        return encoder.bs.toByteArray();
    }

    // ------------------------------------------------------------------
    // Constantes (types.h / layer3.h)
    // ------------------------------------------------------------------

    private static final int GRANULE_SIZE = 576;
    private static final int SBLIMIT = 32;
    private static final int HAN_SIZE = 512;
    private static final double PI = 3.14159265358979;
    private static final double PI36 = 0.087266462599717;
    private static final double PI64 = 0.049087385212;
    private static final double LN2 = 0.69314718;

    private static final int MPEG_I = 3;
    private static final int MPEG_II = 2;
    private static final int MPEG_25 = 0;
    private static final int LAYER_III = 1;
    private static final int MODE_MONO = 3;

    // ------------------------------------------------------------------
    // Tabelas (tables.c / huffman.c, extraidas do fonte C)
    // ------------------------------------------------------------------

    private static final int[] SLEN1_TAB = {0, 0, 0, 0, 3, 1, 1, 1, 2, 2, 2, 3, 3, 3, 4, 4};
    private static final int[] SLEN2_TAB = {0, 1, 2, 3, 0, 1, 2, 3, 1, 2, 3, 1, 2, 3, 2, 3};

    private static final int[] SAMPLERATES = {44100, 48000, 32000, 22050, 24000, 16000, 11025, 12000, 8000};

    // bitrates[indice][versao MPEG]: 2.5, reservado, II, I
    private static final int[][] BITRATES = {
            {-1, -1, -1, -1},
            {8, -1, 8, 32},
            {16, -1, 16, 40},
            {24, -1, 24, 48},
            {32, -1, 32, 56},
            {40, -1, 40, 64},
            {48, -1, 48, 80},
            {56, -1, 56, 96},
            {64, -1, 64, 112},
            {-1, -1, 80, 128},
            {-1, -1, 96, 160},
            {-1, -1, 112, 192},
            {-1, -1, 128, 224},
            {-1, -1, 144, 256},
            {-1, -1, 160, 320},
            {-1, -1, -1, -1},
    };

    private static final int[][] SCALE_FACT_BAND_INDEX = {
            {0, 4, 8, 12, 16, 20, 24, 30, 36, 44, 52, 62, 74, 90, 110, 134, 162, 196, 238, 288, 342, 418, 576},
            {0, 4, 8, 12, 16, 20, 24, 30, 36, 42, 50, 60, 72, 88, 106, 128, 156, 190, 230, 276, 330, 384, 576},
            {0, 4, 8, 12, 16, 20, 24, 30, 36, 44, 54, 66, 82, 102, 126, 156, 194, 240, 296, 364, 448, 550, 576},
            {0, 6, 12, 18, 24, 30, 36, 44, 54, 66, 80, 96, 116, 140, 168, 200, 238, 284, 336, 396, 464, 522, 576},
            {0, 6, 12, 18, 24, 30, 36, 44, 54, 66, 80, 96, 114, 136, 162, 194, 232, 278, 330, 394, 464, 540, 576},
            {0, 6, 12, 18, 24, 30, 36, 44, 45, 66, 80, 96, 116, 140, 168, 200, 238, 248, 336, 396, 464, 522, 576},
            {0, 6, 12, 18, 24, 30, 36, 44, 54, 66, 80, 96, 116, 140, 168, 200, 238, 284, 336, 396, 464, 522, 576},
            {0, 6, 12, 18, 24, 30, 36, 44, 54, 66, 80, 96, 116, 140, 168, 200, 238, 284, 336, 396, 464, 522, 576},
            {0, 12, 24, 36, 48, 60, 72, 88, 108, 132, 160, 192, 232, 280, 336, 400, 476, 566, 568, 570, 572, 574, 576},
    };

    // shine_enwindow ja convertido: (int)(valor * 0x7fffffff)
    private static final int[] ENWINDOW = {
            0, 0, 0, 0, 0, 0, 0, -2147,
            -2147, -2147, -2147, -2147, -2147, -4294, -4294, -4294,
            -4294, -6442, -6442, -6442, -8589, -8589, -10737, -10737,
            -12884, -15032, -17179, -17179, -19327, -21474, -23622, -25769,
            -30064, -32212, -36507, -38654, -42949, -45097, -49392, -53687,
            -60129, -64424, -68719, -75161, -81604, -88046, -92341, -98784,
            -107374, -113816, -120259, -128849, -135291, -141733, -150323, -156766,
            -165356, -173946, -180388, -186831, -195421, -199715, -206158, -212600,
            219043, 223338, 227633, 229780, 231928, 234075, 234075, 231928,
            229780, 225485, 221190, 212600, 204010, 193273, 180388, 167503,
            150323, 130996, 109521, 85899, 57982, 30064, -2147, -36507,
            -73014, -113816, -156766, -201863, -249108, -300647, -354334, -410169,
            -470298, -530428, -594852, -661424, -727996, -796716, -867583, -940597,
            -1015759, -1088774, -1163936, -1239098, -1314259, -1389421, -1462436, -1533303,
            -1604170, -1672889, -1739461, -1801738, -1859720, -1915555, -1964947, -2010044,
            -2048699, -2080911, -2106681, -2123861, -2134598, -2136746, -2130303, -2113123,
            2085206, 2048699, 1999307, 1939177, 1866163, 1780263, 1683627, 1571958,
            1447403, 1309965, 1157493, 994284, 813896, 618475, 412316, 188978,
            -45097, -294205, -558345, -833223, -1120986, -1421634, -1733019, -2055141,
            -2385854, -2727304, -3075196, -3431678, -3794603, -4159675, -4531190, -4902705,
            -5276367, -5650029, -6019396, -6386616, -6747393, -7101728, -7445325, -7780333,
            -8100308, -8405250, -8695161, -8965744, -9214852, -9440338, -9642201, -9814000,
            -9960029, -10073845, -10153302, -10198399, -10204842, -10172630, -10099615, -9983651,
            -9822590, -9614284, -9358733, -9051643, -8695161, -8287139, -7823282, -7305739,
            6732361, 6101001, 5415953, 4670776, 3867618, 3006477, 2085206, 1108101,
            70866, -1022202, -2173253, -3380139, -4642859, -5957119, -7325066, -8744553,
            -10213432, -11729555, -13290776, -14897094, -16542066, -18225693, -19945828, -21698174,
            -23478438, -25286619, -27118423, -28967406, -30835717, -32714765, -34602404, -36494337,
            -38388417, -40280350, -42163693, -44038447, -45896020, -47736413, -49551037, -51339891,
            -53096533, -54818815, -56502442, -58140972, -59732257, -61274150, -62760209, -64188286,
            -65556233, -66857608, -68090263, -69252052, -70340826, -71352291, -72284299, -73134703,
            -73901354, -74582107, -75176960, -75681618, -76096083, -76420353, -76652281, -76791867,
            76839112, 76791867, 76652281, 76420353, 76096083, 75681618, 75176960, 74582107,
            73901354, 73134703, 72284299, 71352291, 70340826, 69252052, 68090263, 66857608,
            65556233, 64188286, 62760209, 61274150, 59732257, 58140972, 56502442, 54818815,
            53096533, 51339891, 49551037, 47736413, 45896020, 44038447, 42163693, 40280350,
            38388417, 36494337, 34602404, 32714765, 30835717, 28967406, 27118423, 25286619,
            23478438, 21698174, 19945828, 18225693, 16542066, 14897094, 13290776, 11729555,
            10213432, 8744553, 7325066, 5957119, 4642859, 3380139, 2173253, 1022202,
            -70866, -1108101, -2085206, -3006477, -3867618, -4670776, -5415953, -6101001,
            6732361, 7305739, 7823282, 8287139, 8695161, 9051643, 9358733, 9614284,
            9822590, 9983651, 10099615, 10172630, 10204842, 10198399, 10153302, 10073845,
            9960029, 9814000, 9642201, 9440338, 9214852, 8965744, 8695161, 8405250,
            8100308, 7780333, 7445325, 7101728, 6747393, 6386616, 6019396, 5650029,
            5276367, 4902705, 4531190, 4159675, 3794603, 3431678, 3075196, 2727304,
            2385854, 2055141, 1733019, 1421634, 1120986, 833223, 558345, 294205,
            45097, -188978, -412316, -618475, -813896, -994284, -1157493, -1309965,
            -1447403, -1571958, -1683627, -1780263, -1866163, -1939177, -1999307, -2048699,
            2085206, 2113123, 2130303, 2136746, 2134598, 2123861, 2106681, 2080911,
            2048699, 2010044, 1964947, 1915555, 1859720, 1801738, 1739461, 1672889,
            1604170, 1533303, 1462436, 1389421, 1314259, 1239098, 1163936, 1088774,
            1015759, 940597, 867583, 796716, 727996, 661424, 594852, 530428,
            470298, 410169, 354334, 300647, 249108, 201863, 156766, 113816,
            73014, 36507, 2147, -30064, -57982, -85899, -109521, -130996,
            -150323, -167503, -180388, -193273, -204010, -212600, -221190, -225485,
            -229780, -231928, -234075, -234075, -231928, -229780, -227633, -223338,
            219043, 212600, 206158, 199715, 195421, 186831, 180388, 173946,
            165356, 156766, 150323, 141733, 135291, 128849, 120259, 113816,
            107374, 98784, 92341, 88046, 81604, 75161, 68719, 64424,
            60129, 53687, 49392, 45097, 42949, 38654, 36507, 32212,
            30064, 25769, 23622, 21474, 19327, 17179, 17179, 15032,
            12884, 10737, 10737, 8589, 8589, 6442, 6442, 6442,
            4294, 4294, 4294, 4294, 2147, 2147, 2147, 2147,
            2147, 2147, 0, 0, 0, 0, 0, 0
    };

    private static final int[] T1HB = {
            1, 1, 1, 0
    };
    private static final int[] T2HB = {
            1, 2, 1, 3, 1, 1, 3, 2, 0
    };
    private static final int[] T3HB = {
            3, 2, 1, 1, 1, 1, 3, 2, 0
    };
    private static final int[] T5HB = {
            1, 2, 6, 5, 3, 1, 4, 4, 7, 5, 7, 1, 6, 1, 1, 0
    };
    private static final int[] T6HB = {
            7, 3, 5, 1, 6, 2, 3, 2, 5, 4, 4, 1, 3, 3, 2, 0
    };
    private static final int[] T7HB = {
            1, 2, 10, 19, 16, 10, 3, 3, 7, 10, 5, 3, 11, 4, 13, 17,
            8, 4, 12, 11, 18, 15, 11, 2, 7, 6, 9, 14, 3, 1, 6, 4,
            5, 3, 2, 0
    };
    private static final int[] T8HB = {
            3, 4, 6, 18, 12, 5, 5, 1, 2, 16, 9, 3, 7, 3, 5, 14,
            7, 3, 19, 17, 15, 13, 10, 4, 13, 5, 8, 11, 5, 1, 12, 4,
            4, 1, 1, 0
    };
    private static final int[] T9HB = {
            7, 5, 9, 14, 15, 7, 6, 4, 5, 5, 6, 7, 7, 6, 8, 8,
            8, 5, 15, 6, 9, 10, 5, 1, 11, 7, 9, 6, 4, 1, 14, 4,
            6, 2, 6, 0
    };
    private static final int[] T10HB = {
            1, 2, 10, 23, 35, 30, 12, 17, 3, 3, 8, 12, 18, 21, 12, 7,
            11, 9, 15, 21, 32, 40, 19, 6, 14, 13, 22, 34, 46, 23, 18, 7,
            20, 19, 33, 47, 27, 22, 9, 3, 31, 22, 41, 26, 21, 20, 5, 3,
            14, 13, 10, 11, 16, 6, 5, 1, 9, 8, 7, 8, 4, 4, 2, 0
    };
    private static final int[] T11HB = {
            3, 4, 10, 24, 34, 33, 21, 15, 5, 3, 4, 10, 32, 17, 11, 10,
            11, 7, 13, 18, 30, 31, 20, 5, 25, 11, 19, 59, 27, 18, 12, 5,
            35, 33, 31, 58, 30, 16, 7, 5, 28, 26, 32, 19, 17, 15, 8, 14,
            14, 12, 9, 13, 14, 9, 4, 1, 11, 4, 6, 6, 6, 3, 2, 0
    };
    private static final int[] T12HB = {
            9, 6, 16, 33, 41, 39, 38, 26, 7, 5, 6, 9, 23, 16, 26, 11,
            17, 7, 11, 14, 21, 30, 10, 7, 17, 10, 15, 12, 18, 28, 14, 5,
            32, 13, 22, 19, 18, 16, 9, 5, 40, 17, 31, 29, 17, 13, 4, 2,
            27, 12, 11, 15, 10, 7, 4, 1, 27, 12, 8, 12, 6, 3, 1, 0
    };
    private static final int[] T13HB = {
            1, 5, 14, 21, 34, 51, 46, 71, 42, 52, 68, 52, 67, 44, 43, 19,
            3, 4, 12, 19, 31, 26, 44, 33, 31, 24, 32, 24, 31, 35, 22, 14,
            15, 13, 23, 36, 59, 49, 77, 65, 29, 40, 30, 40, 27, 33, 42, 16,
            22, 20, 37, 61, 56, 79, 73, 64, 43, 76, 56, 37, 26, 31, 25, 14,
            35, 16, 60, 57, 97, 75, 114, 91, 54, 73, 55, 41, 48, 53, 23, 24,
            58, 27, 50, 96, 76, 70, 93, 84, 77, 58, 79, 29, 74, 49, 41, 17,
            47, 45, 78, 74, 115, 94, 90, 79, 69, 83, 71, 50, 59, 38, 36, 15,
            72, 34, 56, 95, 92, 85, 91, 90, 86, 73, 77, 65, 51, 44, 43, 42,
            43, 20, 30, 44, 55, 78, 72, 87, 78, 61, 46, 54, 37, 30, 20, 16,
            53, 25, 41, 37, 44, 59, 54, 81, 66, 76, 57, 54, 37, 18, 39, 11,
            35, 33, 31, 57, 42, 82, 72, 80, 47, 58, 55, 21, 22, 26, 38, 22,
            53, 25, 23, 38, 70, 60, 51, 36, 55, 26, 34, 23, 27, 14, 9, 7,
            34, 32, 28, 39, 49, 75, 30, 52, 48, 40, 52, 28, 18, 17, 9, 5,
            45, 21, 34, 64, 56, 50, 49, 45, 31, 19, 12, 15, 10, 7, 6, 3,
            48, 23, 20, 39, 36, 35, 53, 21, 16, 23, 13, 10, 6, 1, 4, 2,
            16, 15, 17, 27, 25, 20, 29, 11, 17, 12, 16, 8, 1, 1, 0, 1
    };
    private static final int[] T15HB = {
            7, 12, 18, 53, 47, 76, 124, 108, 89, 123, 108, 119, 107, 81, 122, 63,
            13, 5, 16, 27, 46, 36, 61, 51, 42, 70, 52, 83, 65, 41, 59, 36,
            19, 17, 15, 24, 41, 34, 59, 48, 40, 64, 50, 78, 62, 80, 56, 33,
            29, 28, 25, 43, 39, 63, 55, 93, 76, 59, 93, 72, 54, 75, 50, 29,
            52, 22, 42, 40, 67, 57, 95, 79, 72, 57, 89, 69, 49, 66, 46, 27,
            77, 37, 35, 66, 58, 52, 91, 74, 62, 48, 79, 63, 90, 62, 40, 38,
            125, 32, 60, 56, 50, 92, 78, 65, 55, 87, 71, 51, 73, 51, 70, 30,
            109, 53, 49, 94, 88, 75, 66, 122, 91, 73, 56, 42, 64, 44, 21, 25,
            90, 43, 41, 77, 73, 63, 56, 92, 77, 66, 47, 67, 48, 53, 36, 20,
            71, 34, 67, 60, 58, 49, 88, 76, 67, 106, 71, 54, 38, 39, 23, 15,
            109, 53, 51, 47, 90, 82, 58, 57, 48, 72, 57, 41, 23, 27, 62, 9,
            86, 42, 40, 37, 70, 64, 52, 43, 70, 55, 42, 25, 29, 18, 11, 11,
            118, 68, 30, 55, 50, 46, 74, 65, 49, 39, 24, 16, 22, 13, 14, 7,
            91, 44, 39, 38, 34, 63, 52, 45, 31, 52, 28, 19, 14, 8, 9, 3,
            123, 60, 58, 53, 47, 43, 32, 22, 37, 24, 17, 12, 15, 10, 2, 1,
            71, 37, 34, 30, 28, 20, 17, 26, 21, 16, 10, 6, 8, 6, 2, 0
    };
    private static final int[] T16HB = {
            1, 5, 14, 44, 74, 63, 110, 93, 172, 149, 138, 242, 225, 195, 376, 17,
            3, 4, 12, 20, 35, 62, 53, 47, 83, 75, 68, 119, 201, 107, 207, 9,
            15, 13, 23, 38, 67, 58, 103, 90, 161, 72, 127, 117, 110, 209, 206, 16,
            45, 21, 39, 69, 64, 114, 99, 87, 158, 140, 252, 212, 199, 387, 365, 26,
            75, 36, 68, 65, 115, 101, 179, 164, 155, 264, 246, 226, 395, 382, 362, 9,
            66, 30, 59, 56, 102, 185, 173, 265, 142, 253, 232, 400, 388, 378, 445, 16,
            111, 54, 52, 100, 184, 178, 160, 133, 257, 244, 228, 217, 385, 366, 715, 10,
            98, 48, 91, 88, 165, 157, 148, 261, 248, 407, 397, 372, 380, 889, 884, 8,
            85, 84, 81, 159, 156, 143, 260, 249, 427, 401, 392, 383, 727, 713, 708, 7,
            154, 76, 73, 141, 131, 256, 245, 426, 406, 394, 384, 735, 359, 710, 352, 11,
            139, 129, 67, 125, 247, 233, 229, 219, 393, 743, 737, 720, 885, 882, 439, 4,
            243, 120, 118, 115, 227, 223, 396, 746, 742, 736, 721, 712, 706, 223, 436, 6,
            202, 224, 222, 218, 216, 389, 386, 381, 364, 888, 443, 707, 440, 437, 1728, 4,
            747, 211, 210, 208, 370, 379, 734, 723, 714, 1735, 883, 877, 876, 3459, 865, 2,
            377, 369, 102, 187, 726, 722, 358, 711, 709, 866, 1734, 871, 3458, 870, 434, 0,
            12, 10, 7, 11, 10, 17, 11, 9, 13, 12, 10, 7, 5, 3, 1, 3
    };
    private static final int[] T24HB = {
            15, 13, 46, 80, 146, 262, 248, 434, 426, 669, 653, 649, 621, 517, 1032, 88,
            14, 12, 21, 38, 71, 130, 122, 216, 209, 198, 327, 345, 319, 297, 279, 42,
            47, 22, 41, 74, 68, 128, 120, 221, 207, 194, 182, 340, 315, 295, 541, 18,
            81, 39, 75, 70, 134, 125, 116, 220, 204, 190, 178, 325, 311, 293, 271, 16,
            147, 72, 69, 135, 127, 118, 112, 210, 200, 188, 352, 323, 306, 285, 540, 14,
            263, 66, 129, 126, 119, 114, 214, 202, 192, 180, 341, 317, 301, 281, 262, 12,
            249, 123, 121, 117, 113, 215, 206, 195, 185, 347, 330, 308, 291, 272, 520, 10,
            435, 115, 111, 109, 211, 203, 196, 187, 353, 332, 313, 298, 283, 531, 381, 17,
            427, 212, 208, 205, 201, 193, 186, 177, 169, 320, 303, 286, 268, 514, 377, 16,
            335, 199, 197, 191, 189, 181, 174, 333, 321, 305, 289, 275, 521, 379, 371, 11,
            668, 184, 183, 179, 175, 344, 331, 314, 304, 290, 277, 530, 383, 373, 366, 10,
            652, 346, 171, 168, 164, 318, 309, 299, 287, 276, 263, 513, 375, 368, 362, 6,
            648, 322, 316, 312, 307, 302, 292, 284, 269, 261, 512, 376, 370, 364, 359, 4,
            620, 300, 296, 294, 288, 282, 273, 266, 515, 380, 374, 369, 365, 361, 357, 2,
            1033, 280, 278, 274, 267, 264, 259, 382, 378, 372, 367, 363, 360, 358, 356, 0,
            43, 20, 19, 17, 15, 13, 11, 9, 7, 6, 4, 7, 5, 3, 1, 3
    };
    private static final int[] T32HB = {
            1, 5, 4, 5, 6, 5, 4, 4, 7, 3, 6, 0, 7, 2, 3, 1
    };
    private static final int[] T33HB = {
            15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0
    };
    private static final int[] T1L = {
            1, 3, 2, 3
    };
    private static final int[] T2L = {
            1, 3, 6, 3, 3, 5, 5, 5, 6
    };
    private static final int[] T3L = {
            2, 2, 6, 3, 2, 5, 5, 5, 6
    };
    private static final int[] T5L = {
            1, 3, 6, 7, 3, 3, 6, 7, 6, 6, 7, 8, 7, 6, 7, 8
    };
    private static final int[] T6L = {
            3, 3, 5, 7, 3, 2, 4, 5, 4, 4, 5, 6, 6, 5, 6, 7
    };
    private static final int[] T7L = {
            1, 3, 6, 8, 8, 9, 3, 4, 6, 7, 7, 8, 6, 5, 7, 8,
            8, 9, 7, 7, 8, 9, 9, 9, 7, 7, 8, 9, 9, 10, 8, 8,
            9, 10, 10, 10
    };
    private static final int[] T8L = {
            2, 3, 6, 8, 8, 9, 3, 2, 4, 8, 8, 8, 6, 4, 6, 8,
            8, 9, 8, 8, 8, 9, 9, 10, 8, 7, 8, 9, 10, 10, 9, 8,
            9, 9, 11, 11
    };
    private static final int[] T9L = {
            3, 3, 5, 6, 8, 9, 3, 3, 4, 5, 6, 8, 4, 4, 5, 6,
            7, 8, 6, 5, 6, 7, 7, 8, 7, 6, 7, 7, 8, 9, 8, 7,
            8, 8, 9, 9
    };
    private static final int[] T10L = {
            1, 3, 6, 8, 9, 9, 9, 10, 3, 4, 6, 7, 8, 9, 8, 8,
            6, 6, 7, 8, 9, 10, 9, 9, 7, 7, 8, 9, 10, 10, 9, 10,
            8, 8, 9, 10, 10, 10, 10, 10, 9, 9, 10, 10, 11, 11, 10, 11,
            8, 8, 9, 10, 10, 10, 11, 11, 9, 8, 9, 10, 10, 11, 11, 11
    };
    private static final int[] T11L = {
            2, 3, 5, 7, 8, 9, 8, 9, 3, 3, 4, 6, 8, 8, 7, 8,
            5, 5, 6, 7, 8, 9, 8, 8, 7, 6, 7, 9, 8, 10, 8, 9,
            8, 8, 8, 9, 9, 10, 9, 10, 8, 8, 9, 10, 10, 11, 10, 11,
            8, 7, 7, 8, 9, 10, 10, 10, 8, 7, 8, 9, 10, 10, 10, 10
    };
    private static final int[] T12L = {
            4, 3, 5, 7, 8, 9, 9, 9, 3, 3, 4, 5, 7, 7, 8, 8,
            5, 4, 5, 6, 7, 8, 7, 8, 6, 5, 6, 6, 7, 8, 8, 8,
            7, 6, 7, 7, 8, 8, 8, 9, 8, 7, 8, 8, 8, 9, 8, 9,
            8, 7, 7, 8, 8, 9, 9, 10, 9, 8, 8, 9, 9, 9, 9, 10
    };
    private static final int[] T13L = {
            1, 4, 6, 7, 8, 9, 9, 10, 9, 10, 11, 11, 12, 12, 13, 13,
            3, 4, 6, 7, 8, 8, 9, 9, 9, 9, 10, 10, 11, 12, 12, 12,
            6, 6, 7, 8, 9, 9, 10, 10, 9, 10, 10, 11, 11, 12, 13, 13,
            7, 7, 8, 9, 9, 10, 10, 10, 10, 11, 11, 11, 11, 12, 13, 13,
            8, 7, 9, 9, 10, 10, 11, 11, 10, 11, 11, 12, 12, 13, 13, 14,
            9, 8, 9, 10, 10, 10, 11, 11, 11, 11, 12, 11, 13, 13, 14, 14,
            9, 9, 10, 10, 11, 11, 11, 11, 11, 12, 12, 12, 13, 13, 14, 14,
            10, 9, 10, 11, 11, 11, 12, 12, 12, 12, 13, 13, 13, 14, 16, 16,
            9, 8, 9, 10, 10, 11, 11, 12, 12, 12, 12, 13, 13, 14, 15, 15,
            10, 9, 10, 10, 11, 11, 11, 13, 12, 13, 13, 14, 14, 14, 16, 15,
            10, 10, 10, 11, 11, 12, 12, 13, 12, 13, 14, 13, 14, 15, 16, 17,
            11, 10, 10, 11, 12, 12, 12, 12, 13, 13, 13, 14, 15, 15, 15, 16,
            11, 11, 11, 12, 12, 13, 12, 13, 14, 14, 15, 15, 15, 16, 16, 16,
            12, 11, 12, 13, 13, 13, 14, 14, 14, 14, 14, 15, 16, 15, 16, 16,
            13, 12, 12, 13, 13, 13, 15, 14, 14, 17, 15, 15, 15, 17, 16, 16,
            12, 12, 13, 14, 14, 14, 15, 14, 15, 15, 16, 16, 19, 18, 19, 16
    };
    private static final int[] T15L = {
            3, 4, 5, 7, 7, 8, 9, 9, 9, 10, 10, 11, 11, 11, 12, 13,
            4, 3, 5, 6, 7, 7, 8, 8, 8, 9, 9, 10, 10, 10, 11, 11,
            5, 5, 5, 6, 7, 7, 8, 8, 8, 9, 9, 10, 10, 11, 11, 11,
            6, 6, 6, 7, 7, 8, 8, 9, 9, 9, 10, 10, 10, 11, 11, 11,
            7, 6, 7, 7, 8, 8, 9, 9, 9, 9, 10, 10, 10, 11, 11, 11,
            8, 7, 7, 8, 8, 8, 9, 9, 9, 9, 10, 10, 11, 11, 11, 12,
            9, 7, 8, 8, 8, 9, 9, 9, 9, 10, 10, 10, 11, 11, 12, 12,
            9, 8, 8, 9, 9, 9, 9, 10, 10, 10, 10, 10, 11, 11, 11, 12,
            9, 8, 8, 9, 9, 9, 9, 10, 10, 10, 10, 11, 11, 12, 12, 12,
            9, 8, 9, 9, 9, 9, 10, 10, 10, 11, 11, 11, 11, 12, 12, 12,
            10, 9, 9, 9, 10, 10, 10, 10, 10, 11, 11, 11, 11, 12, 13, 12,
            10, 9, 9, 9, 10, 10, 10, 10, 11, 11, 11, 11, 12, 12, 12, 13,
            11, 10, 9, 10, 10, 10, 11, 11, 11, 11, 11, 11, 12, 12, 13, 13,
            11, 10, 10, 10, 10, 11, 11, 11, 11, 12, 12, 12, 12, 12, 13, 13,
            12, 11, 11, 11, 11, 11, 11, 11, 12, 12, 12, 12, 13, 13, 12, 13,
            12, 11, 11, 11, 11, 11, 11, 12, 12, 12, 12, 12, 13, 13, 13, 13
    };
    private static final int[] T16L = {
            1, 4, 6, 8, 9, 9, 10, 10, 11, 11, 11, 12, 12, 12, 13, 9,
            3, 4, 6, 7, 8, 9, 9, 9, 10, 10, 10, 11, 12, 11, 12, 8,
            6, 6, 7, 8, 9, 9, 10, 10, 11, 10, 11, 11, 11, 12, 12, 9,
            8, 7, 8, 9, 9, 10, 10, 10, 11, 11, 12, 12, 12, 13, 13, 10,
            9, 8, 9, 9, 10, 10, 11, 11, 11, 12, 12, 12, 13, 13, 13, 9,
            9, 8, 9, 9, 10, 11, 11, 12, 11, 12, 12, 13, 13, 13, 14, 10,
            10, 9, 9, 10, 11, 11, 11, 11, 12, 12, 12, 12, 13, 13, 14, 10,
            10, 9, 10, 10, 11, 11, 11, 12, 12, 13, 13, 13, 13, 15, 15, 10,
            10, 10, 10, 11, 11, 11, 12, 12, 13, 13, 13, 13, 14, 14, 14, 10,
            11, 10, 10, 11, 11, 12, 12, 13, 13, 13, 13, 14, 13, 14, 13, 11,
            11, 11, 10, 11, 12, 12, 12, 12, 13, 14, 14, 14, 15, 15, 14, 10,
            12, 11, 11, 11, 12, 12, 13, 14, 14, 14, 14, 14, 14, 13, 14, 11,
            12, 12, 12, 12, 12, 13, 13, 13, 13, 15, 14, 14, 14, 14, 16, 11,
            14, 12, 12, 12, 13, 13, 14, 14, 14, 16, 15, 15, 15, 17, 15, 11,
            13, 13, 11, 12, 14, 14, 13, 14, 14, 15, 16, 15, 17, 15, 14, 11,
            9, 8, 8, 9, 9, 10, 10, 10, 11, 11, 11, 11, 11, 11, 11, 8
    };
    private static final int[] T24L = {
            4, 4, 6, 7, 8, 9, 9, 10, 10, 11, 11, 11, 11, 11, 12, 9,
            4, 4, 5, 6, 7, 8, 8, 9, 9, 9, 10, 10, 10, 10, 10, 8,
            6, 5, 6, 7, 7, 8, 8, 9, 9, 9, 9, 10, 10, 10, 11, 7,
            7, 6, 7, 7, 8, 8, 8, 9, 9, 9, 9, 10, 10, 10, 10, 7,
            8, 7, 7, 8, 8, 8, 8, 9, 9, 9, 10, 10, 10, 10, 11, 7,
            9, 7, 8, 8, 8, 8, 9, 9, 9, 9, 10, 10, 10, 10, 10, 7,
            9, 8, 8, 8, 8, 9, 9, 9, 9, 10, 10, 10, 10, 10, 11, 7,
            10, 8, 8, 8, 9, 9, 9, 9, 10, 10, 10, 10, 10, 11, 11, 8,
            10, 9, 9, 9, 9, 9, 9, 9, 9, 10, 10, 10, 10, 11, 11, 8,
            10, 9, 9, 9, 9, 9, 9, 10, 10, 10, 10, 10, 11, 11, 11, 8,
            11, 9, 9, 9, 9, 10, 10, 10, 10, 10, 10, 11, 11, 11, 11, 8,
            11, 10, 9, 9, 9, 10, 10, 10, 10, 10, 10, 11, 11, 11, 11, 8,
            11, 10, 10, 10, 10, 10, 10, 10, 10, 10, 11, 11, 11, 11, 11, 8,
            11, 10, 10, 10, 10, 10, 10, 10, 11, 11, 11, 11, 11, 11, 11, 8,
            12, 10, 10, 10, 10, 10, 10, 11, 11, 11, 11, 11, 11, 11, 11, 8,
            8, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 8, 8, 8, 8, 4
    };
    private static final int[] T32L = {
            1, 4, 4, 5, 4, 6, 5, 6, 4, 5, 5, 6, 5, 6, 6, 6
    };
    private static final int[] T33L = {
            4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4
    };

    // shine_huffman_table[34]: xlen, ylen, linbits, linmax, codigos, comprimentos
    private static final int[] HUFF_XLEN = {0, 2, 3, 3, 0, 4, 4, 6, 6, 6, 8, 8, 8, 16, 0, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 1, 1};
    private static final int[] HUFF_YLEN = {0, 2, 3, 3, 0, 4, 4, 6, 6, 6, 8, 8, 8, 16, 0, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16};
    private static final int[] HUFF_LINBITS = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 2, 3, 4, 6, 8, 10, 13, 4, 5, 6, 7, 8, 9, 11, 13, 0, 0};
    private static final int[] HUFF_LINMAX = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 3, 7, 15, 63, 255, 1023, 8191, 15, 31, 63, 127, 255, 511, 2047, 8191, 0, 0};
    private static final int[][] HUFF_TABLE = {
            null, T1HB, T2HB, T3HB, null, T5HB, T6HB, T7HB,
            T8HB, T9HB, T10HB, T11HB, T12HB, T13HB, null, T15HB,
            T16HB, T16HB, T16HB, T16HB, T16HB, T16HB, T16HB, T16HB,
            T24HB, T24HB, T24HB, T24HB, T24HB, T24HB, T24HB, T24HB,
            T32HB, T33HB
    };
    private static final int[][] HUFF_HLEN = {
            null, T1L, T2L, T3L, null, T5L, T6L, T7L,
            T8L, T9L, T10L, T11L, T12L, T13L, null, T15L,
            T16L, T16L, T16L, T16L, T16L, T16L, T16L, T16L,
            T24L, T24L, T24L, T24L, T24L, T24L, T24L, T24L,
            T32L, T33L
    };

    // Coeficientes de reducao de aliasing (l3mdct.c, tabela B.9):
    // CA = coef / sqrt(1 + coef^2), CS = 1 / sqrt(1 + coef^2), em fixed-point.
    private static final int[] MDCT_CA = new int[8];
    private static final int[] MDCT_CS = new int[8];

    static {
        double[] coef = {-0.6, -0.535, -0.33, -0.185, -0.095, -0.041, -0.0142, -0.0037};
        for (int i = 0; i < coef.length; i++) {
            MDCT_CA[i] = (int) (coef[i] / Math.sqrt(1.0 + coef[i] * coef[i]) * 2147483647.0);
            MDCT_CS[i] = (int) (1.0 / Math.sqrt(1.0 + coef[i] * coef[i]) * 2147483647.0);
        }
    }

    // ------------------------------------------------------------------
    // Aritmetica fixed-point (mult_noarch_gcc.h)
    // ------------------------------------------------------------------

    private static int mul(int a, int b) {
        return (int) (((long) a * (long) b) >> 32);
    }

    private static int mulsr(int a, int b) {
        return (int) ((((long) a * (long) b) + 0x40000000L) >> 31);
    }

    private static int mulr(int a, int b) {
        return (int) ((((long) a * (long) b) + 0x80000000L) >> 32);
    }

    // ------------------------------------------------------------------
    // Bitstream (bitstream.c): mesmo fluxo de bits, entrega por bytes.
    // ------------------------------------------------------------------

    private static final class BitWriter {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private long acc;
        private int accBits;
        private long totalBits;

        void putBits(int val, int n) {
            if (n <= 0) {
                return;
            }
            long mask = n == 32 ? 0xffffffffL : (1L << n) - 1L;
            acc = (acc << n) | (val & mask);
            accBits += n;
            totalBits += n;
            while (accBits >= 8) {
                accBits -= 8;
                out.write((int) (acc >> accBits) & 0xff);
            }
            acc &= accBits == 0 ? 0L : (1L << accBits) - 1L;
        }

        long getBitsCount() {
            return totalBits;
        }

        void flushToByte() {
            if (accBits > 0) {
                putBits(0, 8 - accBits);
            }
        }

        byte[] toByteArray() {
            return out.toByteArray();
        }
    }

    // ------------------------------------------------------------------
    // Side information de um granule (types.h: gr_info)
    // ------------------------------------------------------------------

    private static final class GrInfo {
        int part2_3Length;
        int bigValues;
        int count1;
        int globalGain;
        int scalefacCompress;
        final int[] tableSelect = new int[3];
        int region0Count;
        int region1Count;
        int preflag;
        int scalefacScale;
        int count1tableSelect;
        int part2Length;
        int sfbLmax;
        int address1;
        int address2;
        int address3;
        int quantizerStepSize;
        final int[] slen = new int[4];
    }

    // ------------------------------------------------------------------
    // Encoder (shine_global_config, versao mono)
    // ------------------------------------------------------------------

    private static final class Encoder {
        // Configuracao (layer3.c: shine_initialise)
        final int samplerateIndex;
        final int version;
        final int bitrateIndex;
        final int granulesPerFrame;
        final int sideinfoLen;
        final int wholeSlotsPerFrame;
        final double fracSlotsPerFrame;
        double slotLag;
        int padding;
        int bitsPerFrame;
        int meanBits;

        final BitWriter bs = new BitWriter();

        // Side info / reservoir
        final GrInfo[] grInfo = {new GrInfo(), new GrInfo()};
        final int[] scfsi = new int[4];
        int resvSize;
        int resvMax;
        int resvDrain;
        final double[] pe = new double[2];

        // Scalefactors (sempre zero no shine, mantidos por fidelidade)
        final int[][] scalefactorL = new int[2][22];

        // Amostras / frequencias
        short[] buffer;
        int bufferPos;
        final int[][] l3Enc = new int[2][GRANULE_SIZE];
        final int[][] mdctFreq = new int[2][GRANULE_SIZE];
        final int[][][] l3SbSample = new int[3][18][SBLIMIT];

        // Subband (l3subband.c)
        int subbandOff;
        final int[][] subbandFl = new int[SBLIMIT][64];
        final int[] subbandX = new int[HAN_SIZE];

        // MDCT (l3mdct.c)
        final int[][] mdctCosL = new int[18][36];

        // Iteration loop (l3loop.c)
        int[] xr;
        final int[] xrsq = new int[GRANULE_SIZE];
        final int[] xrabs = new int[GRANULE_SIZE];
        int xrmax;
        final int[] enTot = new int[2];
        final int[][] en = new int[2][21];
        final int[][] xm = new int[2][21];
        final int[] xrmaxl = new int[2];
        final double[] steptab = new double[128];
        final int[] steptabi = new int[128];
        final int[] int2idx = new int[10000];

        Encoder(int sampleRate, int bitrateKbps) {
            int srIndex = -1;
            for (int i = 0; i < SAMPLERATES.length; i++) {
                if (sampleRate == SAMPLERATES[i]) {
                    srIndex = i;
                    break;
                }
            }
            if (srIndex < 0) {
                throw new IllegalArgumentException("unsupported sampleRate: " + sampleRate);
            }
            samplerateIndex = srIndex;
            version = srIndex < 3 ? MPEG_I : srIndex < 6 ? MPEG_II : MPEG_25;

            int brIndex = -1;
            for (int i = 0; i < BITRATES.length; i++) {
                if (bitrateKbps == BITRATES[i][version]) {
                    brIndex = i;
                    break;
                }
            }
            if (brIndex < 0) {
                throw new IllegalArgumentException(
                        "unsupported bitrateKbps " + bitrateKbps + " for sampleRate " + sampleRate);
            }
            bitrateIndex = brIndex;
            granulesPerFrame = version == MPEG_I ? 2 : 1;

            subbandInitialise();
            mdctInitialise();
            loopInitialise();

            resvMax = 0;
            resvSize = 0;

            double avgSlotsPerFrame = (granulesPerFrame * (double) GRANULE_SIZE / sampleRate)
                    * (1000.0 * bitrateKbps / 8.0);
            // Correcao de bug do shine: quando a media de slots e inteira
            // (ex.: 48 kbps a 32000 Hz = 216), o double cai em 215.999...,
            // o frac_slots vira ~1 e todo frame sai com o bit de padding
            // setado mas com o tamanho sem padding, desalinhando o stream.
            if (Math.abs(avgSlotsPerFrame - Math.round(avgSlotsPerFrame)) < 1e-9) {
                wholeSlotsPerFrame = (int) Math.round(avgSlotsPerFrame);
                fracSlotsPerFrame = 0;
            } else {
                wholeSlotsPerFrame = (int) avgSlotsPerFrame;
                fracSlotsPerFrame = avgSlotsPerFrame - wholeSlotsPerFrame;
            }
            slotLag = -fracSlotsPerFrame;
            if (fracSlotsPerFrame == 0) {
                padding = 0;
            }

            sideinfoLen = granulesPerFrame == 2 ? 8 * (4 + 17) : 8 * (4 + 9);
        }

        // layer3.c: shine_encode_buffer_internal (mono, stride 1)
        void encodeFrame(short[] frame) {
            buffer = frame;
            bufferPos = 0;

            if (fracSlotsPerFrame != 0) {
                padding = slotLag <= fracSlotsPerFrame - 1.0 ? 1 : 0;
                slotLag += padding - fracSlotsPerFrame;
            }
            bitsPerFrame = 8 * (wholeSlotsPerFrame + padding);
            meanBits = (bitsPerFrame - sideinfoLen) / granulesPerFrame;

            long frameStartBits = bs.getBitsCount();
            mdctSub();
            iterationLoop();
            formatBitstream();

            // Bits ancilares: so existem quando o stuffing nao coube nos
            // granules (meanBits > 4095, ver nota da classe); no caminho
            // normal o frame ja sai com bitsPerFrame bits exatos.
            long ancillaryBits = bitsPerFrame - (bs.getBitsCount() - frameStartBits);
            while (ancillaryBits > 0) {
                int chunk = ancillaryBits > 32 ? 32 : (int) ancillaryBits;
                bs.putBits(-1, chunk);
                ancillaryBits -= chunk;
            }
        }

        // --------------------------------------------------------------
        // l3subband.c
        // --------------------------------------------------------------

        private void subbandInitialise() {
            subbandOff = 0;
            for (int i = SBLIMIT - 1; i >= 0; i--) {
                for (int j = 63; j >= 0; j--) {
                    double filter = 1e9 * Math.cos((2 * i + 1) * (16 - j) * PI64);
                    // modf(filter +/- 0.5): truncamento em direcao a zero.
                    filter = (long) (filter >= 0 ? filter + 0.5 : filter - 0.5);
                    subbandFl[i][j] = (int) (filter * (2147483647.0 * 1e-9));
                }
            }
        }

        private void windowFilterSubband(int[] s) {
            int[] y = new int[64];

            // Substitui as 32 amostras mais antigas (ordem invertida, como no C).
            for (int i = 31; i >= 0; i--) {
                subbandX[i + subbandOff] = ((int) buffer[bufferPos++]) << 16;
            }

            for (int i = 63; i >= 0; i--) {
                int value = 0;
                for (int k = 0; k < 8; k++) {
                    value += mul(subbandX[(subbandOff + i + (k << 6)) & (HAN_SIZE - 1)],
                            ENWINDOW[i + (k << 6)]);
                }
                y[i] = value;
            }

            subbandOff = (subbandOff + 480) & (HAN_SIZE - 1);

            for (int i = SBLIMIT - 1; i >= 0; i--) {
                int value = 0;
                for (int j = 63; j >= 0; j--) {
                    value += mul(subbandFl[i][j], y[j]);
                }
                s[i] = value;
            }
        }

        // --------------------------------------------------------------
        // l3mdct.c
        // --------------------------------------------------------------

        private void mdctInitialise() {
            for (int m = 17; m >= 0; m--) {
                for (int k = 35; k >= 0; k--) {
                    mdctCosL[m][k] = (int) (Math.sin(PI36 * (k + 0.5))
                            * Math.cos((PI / 72) * (2 * k + 19) * (2 * m + 1))
                            * 2147483647.0);
                }
            }
        }

        private void mdctSub() {
            int[] mdctIn = new int[36];

            for (int gr = 0; gr < granulesPerFrame; gr++) {
                int[] mdctEnc = mdctFreq[gr];

                for (int k = 0; k < 18; k += 2) {
                    windowFilterSubband(l3SbSample[gr + 1][k]);
                    windowFilterSubband(l3SbSample[gr + 1][k + 1]);
                    for (int band = 1; band < 32; band += 2) {
                        l3SbSample[gr + 1][k + 1][band] *= -1;
                    }
                }

                for (int band = 0; band < 32; band++) {
                    for (int k = 17; k >= 0; k--) {
                        mdctIn[k] = l3SbSample[gr][k][band];
                        mdctIn[k + 18] = l3SbSample[gr + 1][k][band];
                    }

                    for (int k = 17; k >= 0; k--) {
                        int vm = 0;
                        for (int j = 35; j >= 0; j--) {
                            vm += mul(mdctIn[j], mdctCosL[k][j]);
                        }
                        mdctEnc[band * 18 + k] = vm;
                    }

                    if (band != 0) {
                        for (int i = 0; i < 8; i++) {
                            int are = mdctEnc[band * 18 + i];
                            int aim = mdctEnc[(band - 1) * 18 + 17 - i];
                            int tre = (int) (((long) are * MDCT_CS[i]
                                    - (long) aim * MDCT_CA[i]) >> 31);
                            int dim = (int) (((long) are * MDCT_CA[i]
                                    + (long) aim * MDCT_CS[i]) >> 31);
                            mdctEnc[band * 18 + i] = tre;
                            mdctEnc[(band - 1) * 18 + 17 - i] = dim;
                        }
                    }
                }
            }

            for (int k = 0; k < 18; k++) {
                System.arraycopy(l3SbSample[granulesPerFrame][k], 0,
                        l3SbSample[0][k], 0, SBLIMIT);
            }
        }

        // --------------------------------------------------------------
        // reservoir.c
        // --------------------------------------------------------------

        private int maxReservoirBits(double peValue) {
            int mean = meanBits;
            int maxBits = mean;
            if (maxBits > 4095) {
                maxBits = 4095;
            }
            if (resvMax == 0) {
                return maxBits;
            }

            int moreBits = (int) (peValue * 3.1 - mean);
            int addBits = 0;
            if (moreBits > 100) {
                int frac = resvSize * 6 / 10;
                addBits = frac < moreBits ? frac : moreBits;
            }
            int overBits = resvSize - ((resvMax << 3) / 10) - addBits;
            if (overBits > 0) {
                addBits += overBits;
            }
            maxBits += addBits;
            if (maxBits > 4095) {
                maxBits = 4095;
            }
            return maxBits;
        }

        private void resvAdjust(GrInfo gi) {
            resvSize += meanBits - gi.part2_3Length;
        }

        private void resvFrameEnd() {
            int overBits = resvSize - resvMax;
            if (overBits < 0) {
                overBits = 0;
            }
            resvSize -= overBits;
            int stuffingBits = overBits;

            if ((overBits = resvSize % 8) != 0) {
                stuffingBits += overBits;
                resvSize -= overBits;
            }

            if (stuffingBits != 0) {
                GrInfo gi = grInfo[0];
                if (gi.part2_3Length + stuffingBits < 4095) {
                    gi.part2_3Length += stuffingBits;
                } else {
                    for (int gr = 0; gr < granulesPerFrame; gr++) {
                        if (stuffingBits == 0) {
                            break;
                        }
                        GrInfo g = grInfo[gr];
                        int extraBits = 4095 - g.part2_3Length;
                        int bitsThisGr = extraBits < stuffingBits ? extraBits : stuffingBits;
                        g.part2_3Length += bitsThisGr;
                        stuffingBits -= bitsThisGr;
                    }
                    resvDrain = stuffingBits;
                }
            }
        }

        // --------------------------------------------------------------
        // l3loop.c
        // --------------------------------------------------------------

        private void loopInitialise() {
            for (int i = 127; i >= 0; i--) {
                steptab[i] = Math.pow(2.0, (127 - i) / 4.0);
                if (steptab[i] * 2 > 2147483647.0) {
                    steptabi[i] = 2147483647;
                } else {
                    steptabi[i] = (int) (steptab[i] * 2 + 0.5);
                }
            }
            for (int i = 9999; i >= 0; i--) {
                int2idx[i] = (int) (Math.sqrt(Math.sqrt(i) * i) - 0.0946 + 0.5);
            }
        }

        private void iterationLoop() {
            double[][] xmin = new double[2][21];

            for (int gr = 0; gr < granulesPerFrame; gr++) {
                int[] ix = l3Enc[gr];
                xr = mdctFreq[gr];

                xrmax = 0;
                for (int i = GRANULE_SIZE - 1; i >= 0; i--) {
                    xrsq[i] = mulsr(xr[i], xr[i]);
                    xrabs[i] = Math.abs(xr[i]);
                    if (xrabs[i] > xrmax) {
                        xrmax = xrabs[i];
                    }
                }

                GrInfo codInfo = grInfo[gr];
                codInfo.sfbLmax = 21;

                calcXmin(codInfo, xmin, gr);
                if (version == MPEG_I) {
                    calcScfsi(xmin, gr);
                }

                int maxBits = maxReservoirBits(pe[gr]);

                for (int i = 0; i < scalefactorL[gr].length; i++) {
                    scalefactorL[gr][i] = 0;
                }
                for (int i = 3; i >= 0; i--) {
                    codInfo.slen[i] = 0;
                }
                codInfo.part2_3Length = 0;
                codInfo.bigValues = 0;
                codInfo.count1 = 0;
                codInfo.scalefacCompress = 0;
                codInfo.tableSelect[0] = 0;
                codInfo.tableSelect[1] = 0;
                codInfo.tableSelect[2] = 0;
                codInfo.region0Count = 0;
                codInfo.region1Count = 0;
                codInfo.part2Length = 0;
                codInfo.preflag = 0;
                codInfo.scalefacScale = 0;
                codInfo.count1tableSelect = 0;

                if (xrmax != 0) {
                    codInfo.part2_3Length = outerLoop(maxBits, xmin, ix, gr);
                }

                resvAdjust(codInfo);
                codInfo.globalGain = codInfo.quantizerStepSize + 210;
            }

            resvFrameEnd();
        }

        private int outerLoop(int maxBits, double[][] xmin, int[] ix, int gr) {
            GrInfo codInfo = grInfo[gr];
            codInfo.quantizerStepSize = binSearchStepSize(maxBits, ix, codInfo);
            codInfo.part2Length = part2Length(gr);
            int huffBits = maxBits - codInfo.part2Length;
            int bits = innerLoop(ix, huffBits, codInfo);
            codInfo.part2_3Length = codInfo.part2Length + bits;
            return codInfo.part2_3Length;
        }

        private int innerLoop(int[] ix, int maxBits, GrInfo codInfo) {
            int bits;
            if (maxBits < 0) {
                codInfo.quantizerStepSize--;
            }
            do {
                while (quantize(ix, ++codInfo.quantizerStepSize) > 8192) {
                    // dentro do alcance das tabelas
                }
                calcRunlen(ix, codInfo);
                bits = count1Bitcount(ix, codInfo);
                subdivide(codInfo);
                bigvTabSelect(ix, codInfo);
                bits += bigvBitcount(ix, codInfo);
                // No C o laco e while (bits > max_bits); com maxBits >= 0 ele
                // sempre para com quantizerStepSize <= 0 (bits == 0). A guarda
                // abaixo so evita laco infinito num caso inalcancavel.
            } while (bits > maxBits && codInfo.quantizerStepSize < 0);
            return bits;
        }

        private void calcScfsi(double[][] xmin, int gr) {
            int[] scfsiBandLong = {0, 6, 11, 16, 21};
            int[] scalefacBandLong = SCALE_FACT_BAND_INDEX[samplerateIndex];
            int condition = 0;

            xrmaxl[gr] = xrmax;

            int temp = 0;
            for (int i = GRANULE_SIZE - 1; i >= 0; i--) {
                temp += xrsq[i] >> 10;
            }
            enTot[gr] = temp != 0 ? (int) (Math.log(temp * 4.768371584e-7) / LN2) : 0;

            for (int sfb = 20; sfb >= 0; sfb--) {
                int start = scalefacBandLong[sfb];
                int end = scalefacBandLong[sfb + 1];
                temp = 0;
                for (int i = start; i < end; i++) {
                    temp += xrsq[i] >> 10;
                }
                en[gr][sfb] = temp != 0 ? (int) (Math.log(temp * 4.768371584e-7) / LN2) : 0;
                xm[gr][sfb] = xmin[gr][sfb] != 0
                        ? (int) (Math.log(xmin[gr][sfb]) / LN2) : 0;
            }

            if (gr == 1) {
                for (int gr2 = 1; gr2 >= 0; gr2--) {
                    if (xrmaxl[gr2] != 0) {
                        condition++;
                    }
                    condition++;
                }
                if (Math.abs(enTot[0] - enTot[1]) < 10) {
                    condition++;
                }
                int tp = 0;
                for (int sfb = 20; sfb >= 0; sfb--) {
                    tp += Math.abs(en[0][sfb] - en[1][sfb]);
                }
                if (tp < 100) {
                    condition++;
                }

                if (condition == 6) {
                    for (int scfsiBand = 0; scfsiBand < 4; scfsiBand++) {
                        int sum0 = 0;
                        int sum1 = 0;
                        int start = scfsiBandLong[scfsiBand];
                        int end = scfsiBandLong[scfsiBand + 1];
                        for (int sfb = start; sfb < end; sfb++) {
                            sum0 += Math.abs(en[0][sfb] - en[1][sfb]);
                            sum1 += Math.abs(xm[0][sfb] - xm[1][sfb]);
                        }
                        scfsi[scfsiBand] = sum0 < 10 && sum1 < 10 ? 1 : 0;
                    }
                } else {
                    for (int scfsiBand = 0; scfsiBand < 4; scfsiBand++) {
                        scfsi[scfsiBand] = 0;
                    }
                }
            }
        }

        private int part2Length(int gr) {
            GrInfo gi = grInfo[gr];
            int slen1 = SLEN1_TAB[gi.scalefacCompress];
            int slen2 = SLEN2_TAB[gi.scalefacCompress];
            int bits = 0;
            if (gr == 0 || scfsi[0] == 0) {
                bits += 6 * slen1;
            }
            if (gr == 0 || scfsi[1] == 0) {
                bits += 5 * slen1;
            }
            if (gr == 0 || scfsi[2] == 0) {
                bits += 5 * slen2;
            }
            if (gr == 0 || scfsi[3] == 0) {
                bits += 5 * slen2;
            }
            return bits;
        }

        private void calcXmin(GrInfo codInfo, double[][] xmin, int gr) {
            // Sem modelo psicoacustico, xmin e sempre zero (como no C).
            for (int sfb = codInfo.sfbLmax - 1; sfb >= 0; sfb--) {
                xmin[gr][sfb] = 0;
            }
        }

        private int quantize(int[] ix, int stepsize) {
            int index = stepsize + 127;
            if (index < 0) {
                index = 0;
            } else if (index > 127) {
                index = 127;
            }
            int scalei = steptabi[index];

            if (mulr(xrmax, scalei) > 165140) {
                return 16384;
            }
            int max = 0;
            for (int i = 0; i < GRANULE_SIZE; i++) {
                int ln = mulr(Math.abs(xr[i]), scalei);
                if (ln >= 0 && ln < 10000) {
                    ix[i] = int2idx[ln];
                } else {
                    double scale = steptab[index];
                    double dbl = xrabs[i] * scale * 4.656612875e-10;
                    ix[i] = (int) Math.sqrt(Math.sqrt(dbl) * dbl);
                }
                if (max < ix[i]) {
                    max = ix[i];
                }
            }
            return max;
        }

        private int ixMax(int[] ix, int begin, int end) {
            int max = 0;
            for (int i = begin; i < end; i++) {
                if (max < ix[i]) {
                    max = ix[i];
                }
            }
            return max;
        }

        private void calcRunlen(int[] ix, GrInfo codInfo) {
            int i;
            for (i = GRANULE_SIZE; i > 1; i -= 2) {
                if (ix[i - 1] == 0 && ix[i - 2] == 0) {
                    // rzero (nao usado depois, como no C)
                } else {
                    break;
                }
            }
            codInfo.count1 = 0;
            for (; i > 3; i -= 4) {
                if (ix[i - 1] <= 1 && ix[i - 2] <= 1 && ix[i - 3] <= 1 && ix[i - 4] <= 1) {
                    codInfo.count1++;
                } else {
                    break;
                }
            }
            codInfo.bigValues = i >> 1;
        }

        private int count1Bitcount(int[] ix, GrInfo codInfo) {
            int sum0 = 0;
            int sum1 = 0;
            int i = codInfo.bigValues << 1;
            for (int k = 0; k < codInfo.count1; i += 4, k++) {
                int v = ix[i];
                int w = ix[i + 1];
                int x = ix[i + 2];
                int y = ix[i + 3];
                int p = v + (w << 1) + (x << 2) + (y << 3);
                int signbits = 0;
                if (v != 0) {
                    signbits++;
                }
                if (w != 0) {
                    signbits++;
                }
                if (x != 0) {
                    signbits++;
                }
                if (y != 0) {
                    signbits++;
                }
                sum0 += signbits + HUFF_HLEN[32][p];
                sum1 += signbits + HUFF_HLEN[33][p];
            }
            if (sum0 < sum1) {
                codInfo.count1tableSelect = 0;
                return sum0;
            } else {
                codInfo.count1tableSelect = 1;
                return sum1;
            }
        }

        private void subdivide(GrInfo codInfo) {
            // subdv_table do l3loop.c: {region0_count, region1_count}
            final int[][] subdvTable = {
                    {0, 0}, {0, 0}, {0, 0}, {0, 0}, {0, 0}, {0, 1}, {1, 1},
                    {1, 1}, {1, 2}, {2, 2}, {2, 3}, {2, 3}, {3, 4}, {3, 4},
                    {3, 4}, {4, 5}, {4, 5}, {4, 6}, {5, 6}, {5, 6}, {5, 7},
                    {6, 7}, {6, 7}
            };

            if (codInfo.bigValues == 0) {
                codInfo.region0Count = 0;
                codInfo.region1Count = 0;
            } else {
                int[] scalefacBandLong = SCALE_FACT_BAND_INDEX[samplerateIndex];
                int bigvaluesRegion = 2 * codInfo.bigValues;

                int scfbAnz = 0;
                while (scalefacBandLong[scfbAnz] < bigvaluesRegion) {
                    scfbAnz++;
                }

                int thiscount;
                for (thiscount = subdvTable[scfbAnz][0]; thiscount > 0; thiscount--) {
                    if (scalefacBandLong[thiscount + 1] <= bigvaluesRegion) {
                        break;
                    }
                }
                codInfo.region0Count = thiscount;
                codInfo.address1 = scalefacBandLong[thiscount + 1];

                int base = codInfo.region0Count + 1;
                for (thiscount = subdvTable[scfbAnz][1]; thiscount > 0; thiscount--) {
                    if (scalefacBandLong[base + thiscount + 1] <= bigvaluesRegion) {
                        break;
                    }
                }
                codInfo.region1Count = thiscount;
                codInfo.address2 = scalefacBandLong[base + thiscount + 1];
                codInfo.address3 = bigvaluesRegion;
            }
        }

        private void bigvTabSelect(int[] ix, GrInfo codInfo) {
            codInfo.tableSelect[0] = 0;
            codInfo.tableSelect[1] = 0;
            codInfo.tableSelect[2] = 0;
            if (codInfo.address1 > 0) {
                codInfo.tableSelect[0] = newChooseTable(ix, 0, codInfo.address1);
            }
            if (codInfo.address2 > codInfo.address1) {
                codInfo.tableSelect[1] = newChooseTable(ix, codInfo.address1, codInfo.address2);
            }
            if ((codInfo.bigValues << 1) > codInfo.address2) {
                codInfo.tableSelect[2] = newChooseTable(ix, codInfo.address2,
                        codInfo.bigValues << 1);
            }
        }

        private int newChooseTable(int[] ix, int begin, int end) {
            int max = ixMax(ix, begin, end);
            if (max == 0) {
                return 0;
            }
            int choice0 = 0;
            int choice1 = 0;
            int sum0;
            int sum1;

            if (max < 15) {
                // Fiel ao C: a busca desce de 13 e para na primeira tabela com
                // xlen > max (na pratica, a tabela 13), comparando depois com
                // a tabela 15 no switch abaixo.
                for (int i = 13; i >= 0; i--) {
                    if (HUFF_XLEN[i] > max) {
                        choice0 = i;
                        break;
                    }
                }
                sum0 = countBit(ix, begin, end, choice0);
                switch (choice0) {
                    case 2:
                        sum1 = countBit(ix, begin, end, 3);
                        if (sum1 <= sum0) {
                            choice0 = 3;
                        }
                        break;
                    case 5:
                        sum1 = countBit(ix, begin, end, 6);
                        if (sum1 <= sum0) {
                            choice0 = 6;
                        }
                        break;
                    case 7:
                        sum1 = countBit(ix, begin, end, 8);
                        if (sum1 <= sum0) {
                            choice0 = 8;
                            sum0 = sum1;
                        }
                        sum1 = countBit(ix, begin, end, 9);
                        if (sum1 <= sum0) {
                            choice0 = 9;
                        }
                        break;
                    case 10:
                        sum1 = countBit(ix, begin, end, 11);
                        if (sum1 <= sum0) {
                            choice0 = 11;
                            sum0 = sum1;
                        }
                        sum1 = countBit(ix, begin, end, 12);
                        if (sum1 <= sum0) {
                            choice0 = 12;
                        }
                        break;
                    case 13:
                        sum1 = countBit(ix, begin, end, 15);
                        if (sum1 <= sum0) {
                            choice0 = 15;
                        }
                        break;
                    default:
                        break;
                }
            } else {
                max -= 15;
                for (int i = 15; i < 24; i++) {
                    if (HUFF_LINMAX[i] >= max) {
                        choice0 = i;
                        break;
                    }
                }
                for (int i = 24; i < 32; i++) {
                    if (HUFF_LINMAX[i] >= max) {
                        choice1 = i;
                        break;
                    }
                }
                sum0 = countBit(ix, begin, end, choice0);
                sum1 = countBit(ix, begin, end, choice1);
                if (sum1 < sum0) {
                    choice0 = choice1;
                }
            }
            return choice0;
        }

        private int bigvBitcount(int[] ix, GrInfo gi) {
            int bits = 0;
            if (gi.tableSelect[0] != 0) {
                bits += countBit(ix, 0, gi.address1, gi.tableSelect[0]);
            }
            if (gi.tableSelect[1] != 0) {
                bits += countBit(ix, gi.address1, gi.address2, gi.tableSelect[1]);
            }
            if (gi.tableSelect[2] != 0) {
                bits += countBit(ix, gi.address2, gi.address3, gi.tableSelect[2]);
            }
            return bits;
        }

        private int countBit(int[] ix, int start, int end, int table) {
            if (table == 0) {
                return 0;
            }
            int ylen = HUFF_YLEN[table];
            int linbits = HUFF_LINBITS[table];
            int[] hlen = HUFF_HLEN[table];
            int sum = 0;

            if (table > 15) {
                for (int i = start; i < end; i += 2) {
                    int x = ix[i];
                    int y = ix[i + 1];
                    if (x > 14) {
                        x = 15;
                        sum += linbits;
                    }
                    if (y > 14) {
                        y = 15;
                        sum += linbits;
                    }
                    sum += hlen[x * ylen + y];
                    if (x != 0) {
                        sum++;
                    }
                    if (y != 0) {
                        sum++;
                    }
                }
            } else {
                for (int i = start; i < end; i += 2) {
                    int x = ix[i];
                    int y = ix[i + 1];
                    sum += hlen[x * ylen + y];
                    if (x != 0) {
                        sum++;
                    }
                    if (y != 0) {
                        sum++;
                    }
                }
            }
            return sum;
        }

        private int binSearchStepSize(int desiredRate, int[] ix, GrInfo codInfo) {
            int next = -120;
            int count = 120;
            do {
                int half = count / 2;
                int bit;
                if (quantize(ix, next + half) > 8192) {
                    bit = 100000;
                } else {
                    calcRunlen(ix, codInfo);
                    bit = count1Bitcount(ix, codInfo);
                    subdivide(codInfo);
                    bigvTabSelect(ix, codInfo);
                    bit += bigvBitcount(ix, codInfo);
                }
                if (bit < desiredRate) {
                    count = half;
                } else {
                    next += half;
                    count -= half;
                }
            } while (count > 1);
            return next;
        }

        // --------------------------------------------------------------
        // l3bitstream.c
        // --------------------------------------------------------------

        private void formatBitstream() {
            for (int gr = 0; gr < granulesPerFrame; gr++) {
                int[] pi = l3Enc[gr];
                int[] pr = mdctFreq[gr];
                for (int i = 0; i < GRANULE_SIZE; i++) {
                    if (pr[i] < 0 && pi[i] > 0) {
                        pi[i] *= -1;
                    }
                }
            }
            encodeSideInfo();
            encodeMainData();
        }

        private void encodeMainData() {
            for (int gr = 0; gr < granulesPerFrame; gr++) {
                GrInfo gi = grInfo[gr];
                int slen1 = SLEN1_TAB[gi.scalefacCompress];
                int slen2 = SLEN2_TAB[gi.scalefacCompress];
                int[] ix = l3Enc[gr];

                if (gr == 0 || scfsi[0] == 0) {
                    for (int sfb = 0; sfb < 6; sfb++) {
                        bs.putBits(scalefactorL[gr][sfb], slen1);
                    }
                }
                if (gr == 0 || scfsi[1] == 0) {
                    for (int sfb = 6; sfb < 11; sfb++) {
                        bs.putBits(scalefactorL[gr][sfb], slen1);
                    }
                }
                if (gr == 0 || scfsi[2] == 0) {
                    for (int sfb = 11; sfb < 16; sfb++) {
                        bs.putBits(scalefactorL[gr][sfb], slen2);
                    }
                }
                if (gr == 0 || scfsi[3] == 0) {
                    for (int sfb = 16; sfb < 21; sfb++) {
                        bs.putBits(scalefactorL[gr][sfb], slen2);
                    }
                }

                huffmanCodeBits(ix, gi);
            }
        }

        private void encodeSideInfo() {
            bs.putBits(0x7ff, 11);
            bs.putBits(version, 2);
            bs.putBits(LAYER_III, 2);
            bs.putBits(1, 1); // !crc
            bs.putBits(bitrateIndex, 4);
            bs.putBits(samplerateIndex % 3, 2);
            bs.putBits(padding, 1);
            bs.putBits(0, 1); // ext
            bs.putBits(MODE_MONO, 2);
            bs.putBits(0, 2); // mode_ext
            bs.putBits(0, 1); // copyright
            bs.putBits(1, 1); // original (default do shine)
            bs.putBits(0, 2); // emph: NONE

            if (version == MPEG_I) {
                bs.putBits(0, 9); // main_data_begin
                bs.putBits(0, 5); // private_bits (mono)
                for (int scfsiBand = 0; scfsiBand < 4; scfsiBand++) {
                    bs.putBits(scfsi[scfsiBand], 1);
                }
            } else {
                bs.putBits(0, 8); // main_data_begin
                bs.putBits(0, 1); // private_bits (mono)
            }

            for (int gr = 0; gr < granulesPerFrame; gr++) {
                GrInfo gi = grInfo[gr];
                bs.putBits(gi.part2_3Length, 12);
                bs.putBits(gi.bigValues, 9);
                bs.putBits(gi.globalGain, 8);
                bs.putBits(gi.scalefacCompress, version == MPEG_I ? 4 : 9);
                bs.putBits(0, 1); // window_switching_flag
                for (int region = 0; region < 3; region++) {
                    bs.putBits(gi.tableSelect[region], 5);
                }
                bs.putBits(gi.region0Count, 4);
                bs.putBits(gi.region1Count, 3);
                if (version == MPEG_I) {
                    bs.putBits(gi.preflag, 1);
                }
                bs.putBits(gi.scalefacScale, 1);
                bs.putBits(gi.count1tableSelect, 1);
            }
        }

        private void huffmanCodeBits(int[] ix, GrInfo gi) {
            int[] scalefac = SCALE_FACT_BAND_INDEX[samplerateIndex];
            long bits = bs.getBitsCount();

            int bigvalues = gi.bigValues << 1;
            int scalefacIndex = gi.region0Count + 1;
            int region1Start = scalefac[scalefacIndex];
            scalefacIndex += gi.region1Count + 1;
            int region2Start = scalefac[scalefacIndex];

            for (int i = 0; i < bigvalues; i += 2) {
                int idx = (i >= region1Start ? 1 : 0) + (i >= region2Start ? 1 : 0);
                int tableindex = gi.tableSelect[idx];
                if (tableindex != 0) {
                    huffmanCode(tableindex, ix[i], ix[i + 1]);
                }
            }

            int count1End = bigvalues + (gi.count1 << 2);
            for (int i = bigvalues; i < count1End; i += 4) {
                huffmanCoderCount1(gi.count1tableSelect + 32,
                        ix[i], ix[i + 1], ix[i + 2], ix[i + 3]);
            }

            bits = bs.getBitsCount() - bits;
            bits = gi.part2_3Length - gi.part2Length - bits;
            if (bits > 0) {
                long stuffingWords = bits / 32;
                int remainingBits = (int) (bits % 32);
                while (stuffingWords-- > 0) {
                    bs.putBits(-1, 32);
                }
                if (remainingBits != 0) {
                    bs.putBits(-1, remainingBits);
                }
            }
        }

        private void huffmanCoderCount1(int table, int v, int w, int x, int y) {
            int signv = v > 0 ? 0 : 1;
            int signw = w > 0 ? 0 : 1;
            int signx = x > 0 ? 0 : 1;
            int signy = y > 0 ? 0 : 1;
            v = Math.abs(v);
            w = Math.abs(w);
            x = Math.abs(x);
            y = Math.abs(y);

            int p = v + (w << 1) + (x << 2) + (y << 3);
            bs.putBits(HUFF_TABLE[table][p], HUFF_HLEN[table][p]);

            int code = 0;
            int cbits = 0;
            if (v != 0) {
                code = signv;
                cbits = 1;
            }
            if (w != 0) {
                code = (code << 1) | signw;
                cbits++;
            }
            if (x != 0) {
                code = (code << 1) | signx;
                cbits++;
            }
            if (y != 0) {
                code = (code << 1) | signy;
                cbits++;
            }
            bs.putBits(code, cbits);
        }

        private void huffmanCode(int tableSelect, int x, int y) {
            int signx = x > 0 ? 0 : 1;
            int signy = y > 0 ? 0 : 1;
            x = Math.abs(x);
            y = Math.abs(y);

            int ylen = HUFF_YLEN[tableSelect];

            if (tableSelect > 15) {
                int linbits = HUFF_LINBITS[tableSelect];
                int linbitsx = 0;
                int linbitsy = 0;
                if (x > 14) {
                    linbitsx = x - 15;
                    x = 15;
                }
                if (y > 14) {
                    linbitsy = y - 15;
                    y = 15;
                }

                int idx = x * ylen + y;
                int code = HUFF_TABLE[tableSelect][idx];
                int cbits = HUFF_HLEN[tableSelect][idx];
                int ext = 0;
                int xbits = 0;
                if (x > 14) {
                    ext |= linbitsx;
                    xbits += linbits;
                }
                if (x != 0) {
                    ext = (ext << 1) | signx;
                    xbits += 1;
                }
                if (y > 14) {
                    ext = (ext << linbits) | linbitsy;
                    xbits += linbits;
                }
                if (y != 0) {
                    ext = (ext << 1) | signy;
                    xbits += 1;
                }

                bs.putBits(code, cbits);
                bs.putBits(ext, xbits);
            } else {
                int idx = x * ylen + y;
                int code = HUFF_TABLE[tableSelect][idx];
                int cbits = HUFF_HLEN[tableSelect][idx];
                if (x != 0) {
                    code = (code << 1) | signx;
                    cbits += 1;
                }
                if (y != 0) {
                    code = (code << 1) | signy;
                    cbits += 1;
                }
                bs.putBits(code, cbits);
            }
        }
    }
}
