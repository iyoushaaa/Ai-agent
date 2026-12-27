CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS public.memories (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    category text NOT NULL DEFAULT 'general',
    content text NOT NULL,
    embedding vector(768),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.timetable_items (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    title text NOT NULL,
    start_time text NOT NULL,
    end_time text NOT NULL,
    notes text DEFAULT '',
    completed boolean DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.memories ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.timetable_items ENABLE ROW LEVEL SECURITY;

CREATE OR REPLACE FUNCTION public.match_memories(
    query_embedding vector(768),
    match_count int DEFAULT 8
)
RETURNS TABLE (
    id uuid,
    category text,
    content text,
    created_at timestamptz,
    similarity float
)
LANGUAGE sql STABLE
AS $$
    SELECT
        m.id,
        m.category,
        m.content,
        m.created_at,
        1 - (m.embedding <=> query_embedding) AS similarity
    FROM public.memories m
    WHERE m.embedding IS NOT NULL
    ORDER BY m.embedding <=> query_embedding
    LIMIT match_count;
$$;

GRANT USAGE ON SCHEMA public TO service_role;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.memories TO service_role;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.timetable_items TO service_role;
GRANT EXECUTE ON FUNCTION public.match_memories(vector(768), int) TO service_role;
